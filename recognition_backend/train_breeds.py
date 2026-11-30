"""Fine-tune and evaluate breed classifiers, then export DogLens-compatible bundles."""

import argparse
import csv
import hashlib
import json
import math
import re
import time
from collections import Counter
from pathlib import Path

import numpy as np
import onnxruntime as ort
import torch
from PIL import Image, ImageOps
from torch import nn
from torch.utils.data import DataLoader, Dataset, WeightedRandomSampler
from torchvision import models, transforms

ARCHITECTURES = {
    "resnet50": models.ResNet50_Weights.IMAGENET1K_V2,
    "efficientnet_b0": models.EfficientNet_B0_Weights.IMAGENET1K_V1,
    "mobilenet_v3_large": models.MobileNet_V3_Large_Weights.IMAGENET1K_V2,
}
MEAN = (.485, .456, .406)
STD = (.229, .224, .225)
SPLITS = ("train", "validation", "test", "real")


def load_manifest(path, require_sources=False):
    splits = {split: [] for split in SPLITS}
    groups, paths = {}, set()
    source_groups = {}
    digests = {}
    with path.open(encoding="utf-8-sig", newline="") as stream:
        for row in csv.DictReader(stream):
            split, dog_id, group = (row[key].strip() for key in ("split", "dog_id", "group_id"))
            image = (path.parent / row["image"]).resolve(strict=True)
            if split not in splits or not group or not re.fullmatch(r"[a-z0-9_]+", dog_id):
                raise ValueError(f"Invalid manifest row for {image}")
            if image in paths or groups.setdefault(group, split) != split:
                raise ValueError(f"Duplicate image or individual shared by splits: {image}, {group}")
            source_group = (row.get("source_group") or "").strip()
            if source_group and source_groups.setdefault(source_group, split) != split:
                raise ValueError(f"Source group shared by splits: {image}, {source_group}")
            paths.add(image)
            if require_sources:
                if not all((row.get(field) or "").strip() for field in ("source", "label_evidence")):
                    raise ValueError(f"Missing source or label evidence for {image}")
                with image.open("rb") as content:
                    digest = hashlib.file_digest(content, "sha256").digest()
                if digest in digests:
                    raise ValueError(f"Identical image files: {digests[digest]} and {image}")
                digests[digest] = image
            box = tuple(map(float, row["box"].split())) if row.get("box") else None
            if box is not None and (
                len(box) != 4 or not all(map(math.isfinite, box)) or box[0] >= box[2] or box[1] >= box[3]
            ):
                raise ValueError(f"Invalid bounding box for {image}")
            splits[split].append((image, dog_id, box))
    labels = sorted({label for _, label, _ in splits["train"]})
    if len(labels) < 2:
        raise ValueError("Training requires at least two breeds")
    for split in ("validation", "test"):
        if {label for _, label, _ in splits[split]} != set(labels):
            raise ValueError(f"{split} must contain every training breed")
    if any(label not in labels for _, label, _ in splits["real"]):
        raise ValueError("RealDogs labels must appear in training")
    return splits, labels


class DogPhotos(Dataset):
    def __init__(self, rows, labels, augment=False, color_augmentation=False):
        self.rows = rows
        self.indices = {label: index for index, label in enumerate(labels)}
        augmentation = [
            transforms.RandomHorizontalFlip(),
            transforms.RandomAffine(10, translate=(.04, .04), fill=114),
            transforms.ColorJitter(brightness=.15, contrast=.15, saturation=.1),
        ] if augment else []
        if augment and color_augmentation:
            augmentation.extend([transforms.ColorJitter(hue=.08), transforms.RandomGrayscale(p=.3)])
        self.transform = transforms.Compose([*augmentation, transforms.ToTensor(), transforms.Normalize(MEAN, STD)])

    def __len__(self):
        return len(self.rows)

    def picture(self, index):
        path, label, box = self.rows[index]
        with Image.open(path) as source:
            image = ImageOps.exif_transpose(source).convert("RGB")
        x1, y1, x2, y2 = box or (0, 0, *image.size)
        x1, y1 = max(x1, 0), max(y1, 0)
        x2, y2 = min(x2, image.width), min(y2, image.height)
        if x1 >= x2 or y1 >= y2:
            raise ValueError(f"Bounding box does not intersect {path}")
        side = max(x2 - x1, y2 - y1) * (1.18 if box else 1)
        left, top = (x1 + x2 - side) / 2, (y1 + y2 - side) / 2
        crop = image.transform(
            (224, 224), Image.Transform.EXTENT, (left, top, left + side, top + side),
            resample=Image.Resampling.BILINEAR, fillcolor=(114, 114, 114),
        )
        area = None if box is None else (
            max(0, math.floor((x1 - left) * 224 / side)), max(0, math.floor((y1 - top) * 224 / side)),
            min(224, math.ceil((x2 - left) * 224 / side)), min(224, math.ceil((y2 - top) * 224 / side)),
        )
        return crop, self.indices[label], area

    def __getitem__(self, index):
        crop, label, _ = self.picture(index)
        return self.transform(crop), label


@torch.no_grad()
def predict(model, loader, device):
    logits, targets = [], []
    model.eval()
    for images, labels in loader:
        logits.append(model(images.to(device)).float().cpu())
        targets.append(labels)
    return torch.cat(logits), torch.cat(targets)


def metrics(logits, labels, temperature):
    scores = (logits / temperature).softmax(1)
    confidence, predicted = scores.max(1)
    correct = predicted == labels
    n = logits.shape[1]
    confusion = torch.bincount(labels * n + predicted, minlength=n * n).reshape(n, n)
    denominator = confusion.sum(0) + confusion.sum(1)
    present = denominator > 0
    f1 = 2 * confusion.diag()[present] / denominator[present]
    bins = (confidence * 15).long().clamp_max(14)
    ece = sum(abs((correct[bins == i].float() - confidence[bins == i]).sum()).item()
              for i in range(15)) / len(labels)
    return {
        "images": len(labels), "top1": correct.float().mean().item(),
        "top5": (scores.topk(min(5, n)).indices == labels[:, None]).any(1).float().mean().item(),
        "macro_f1": f1.mean().item(), "ece": ece, "confusion_matrix": confusion.tolist(),
    }


def fit_temperature(logits, labels):
    log_temperature = torch.zeros((), requires_grad=True)
    optimizer = torch.optim.LBFGS([log_temperature], max_iter=50, line_search_fn="strong_wolfe")

    def closure():
        optimizer.zero_grad()
        loss = nn.functional.cross_entropy(logits / log_temperature.clamp(-4, 4).exp(), labels)
        loss.backward()
        return loss

    optimizer.step(closure)
    return log_temperature.detach().clamp(-4, 4).exp().item()


def train(model, head, loaders, device, args):
    head_parameters = {id(parameter) for parameter in head.parameters()}
    backbone = [parameter for parameter in model.parameters() if id(parameter) not in head_parameters]
    loss_fn = nn.CrossEntropyLoss(label_smoothing=.1)
    amp = device.type == "cuda"
    scaler = torch.amp.GradScaler("cuda", enabled=amp)
    best_loss, best_state = float("inf"), None
    for frozen, epochs in ((True, args.head_epochs), (False, args.fine_epochs)):
        for parameter in model.parameters():
            parameter.requires_grad_(not frozen)
        head.requires_grad_(True)
        groups = [{"params": head.parameters(), "lr": .001}]
        if not frozen:
            groups.append({"params": backbone, "lr": .0001})
        optimizer = torch.optim.AdamW(groups, weight_decay=.0001)
        scheduler = torch.optim.lr_scheduler.CosineAnnealingLR(optimizer, T_max=max(1, epochs))
        stale = 0
        for epoch in range(epochs):
            model.eval() if frozen else model.train()
            head.train()
            for images, labels in loaders["train"]:
                optimizer.zero_grad(set_to_none=True)
                with torch.autocast(device_type=device.type, enabled=amp):
                    loss = loss_fn(model(images.to(device)), labels.to(device))
                scaler.scale(loss).backward()
                scaler.step(optimizer)
                scaler.update()
            scheduler.step()
            logits, labels = predict(model, loaders["validation"], device)
            loss = nn.functional.cross_entropy(logits, labels).item()
            print(f"{'head' if frozen else 'fine-tune'} epoch {epoch + 1}: validation NLL {loss:.4f}", flush=True)
            if loss < best_loss:
                best_loss = loss
                best_state = {key: value.detach().cpu().clone() for key, value in model.state_dict().items()}
                stale = 0
            else:
                stale += 1
                if stale >= 7:
                    break
        if best_state is not None:
            model.load_state_dict(best_state)


def grad_cam(model, layer, dataset, count, output, device):
    report = []
    indices = torch.randperm(len(dataset), generator=torch.Generator().manual_seed(0)).tolist()
    for index in indices[:count]:
        image, label, box = dataset.picture(index)
        activations = []
        handle = layer.register_forward_hook(lambda module, inputs, value: activations.append(value))
        try:
            tensor = dataset.transform(image).unsqueeze(0).to(device).requires_grad_(True)
            logits = model(tensor)
            predicted = logits.argmax(1).item()
            activation = activations[0]
            gradient, = torch.autograd.grad(logits[0, predicted], activation)
            heat = (activation * gradient.mean((-2, -1), keepdim=True)).sum(dim=1, keepdim=True).relu()
            heat = nn.functional.interpolate(heat, (224, 224), mode="bilinear", align_corners=False)
            heat = heat.detach().cpu().numpy()[0, 0]
        finally:
            handle.remove()
        energy = None
        if box is not None and heat.sum() > 0:
            left, top, right, bottom = box
            energy = float(heat[top:bottom, left:right].sum() / heat.sum())
        alpha = (heat / max(float(heat.max()), 1e-12) * 160).astype(np.uint8)
        overlay = Image.composite(Image.new("RGB", image.size, "#ff3000"), image, Image.fromarray(alpha))
        filename = f"grad-cam-{index:03}.jpg"
        overlay.save(output / filename)
        report.append({"file": filename, "correct": label == predicted, "energy_in_box": energy,
                       "box_area_fraction": None if box is None else (box[2]-box[0])*(box[3]-box[1]) / 224**2})
    return report


def evaluate_baseline(bundle, datasets, labels):
    metadata = json.loads((bundle / "model-metadata.json").read_text(encoding="utf-8"))
    catalog = json.loads((bundle / "breed-catalog.json").read_text(encoding="utf-8"))
    indices = {}
    for index, entry in enumerate(catalog):
        if entry is not None:
            indices.setdefault(entry["id"], []).append(index)
    options = ort.SessionOptions()
    options.intra_op_num_threads = 2
    session = ort.InferenceSession(str(bundle / metadata["model"]), options, providers=["CPUExecutionProvider"])
    name = session.get_inputs()[0].name
    unmatched = [i for i, entry in enumerate(catalog) if entry is None or entry["id"] not in labels]
    report = {}
    for split in ("test", "real"):
        dataset = datasets[split]
        targets, logits = [], []
        for row, (_, label, _) in enumerate(dataset.rows):
            if label not in indices:
                continue
            image, target = dataset[row]
            scores = torch.from_numpy(session.run(None, {name: image[None].numpy()})[0][0])
            # Preserve competition from baseline-only classes by folding their highest logit into OTHER.
            mapped = [scores[indices[breed]].max() if breed in indices else torch.tensor(float("-inf"))
                      for breed in labels]
            mapped.append(scores[unmatched].max() if unmatched else torch.tensor(float("-inf")))
            logits.append(torch.stack(mapped))
            targets.append(target)
        if targets:
            report[split] = metrics(torch.stack(logits), torch.tensor(targets),
                                    metadata["calibration"]["temperature"])
    return {"architecture": metadata["backbone"], "excluded_breeds": sorted(set(labels) - indices.keys()),
            "confusion_labels": [*labels, "other"], "metrics": report}


def summarize_runs(runs, split):
    summary = {}
    for metric in ("top1", "top5", "macro_f1", "ece"):
        values = [run[split][metric] for run in runs]
        summary[metric] = {"mean": float(np.mean(values)),
                           "std": float(np.std(values, ddof=1)) if len(values) > 1 else None}
    return summary


def run(args, architecture, seed, datasets, labels):
    torch.manual_seed(seed)
    device = torch.device(args.device or ("cuda" if torch.cuda.is_available() else "cpu"))
    output = args.output / architecture / str(seed)
    output.mkdir(parents=True, exist_ok=False)
    loaders = {}
    for split, dataset in datasets.items():
        if not len(dataset):
            continue
        sampler = None
        if split == "train" and args.balance_classes:
            counts = Counter(label for _, label, _ in dataset.rows)
            weights = [1 / counts[label] for _, label, _ in dataset.rows]
            sampler = WeightedRandomSampler(weights, len(dataset))
        loaders[split] = DataLoader(
            dataset, batch_size=args.batch_size, shuffle=split == "train" and sampler is None,
            sampler=sampler, num_workers=args.workers, pin_memory=device.type == "cuda",
        )
    weights = None if args.random_init else ARCHITECTURES[architecture]
    model = models.get_model(architecture, weights=weights)
    if architecture == "resnet50":
        head = model.fc = nn.Linear(model.fc.in_features, len(labels))
        layer = model.layer4
    else:
        last = model.classifier[-1]
        head = model.classifier[-1] = nn.Linear(last.in_features, len(labels))
        layer = model.features[-1]
    model.to(device)
    train(model, head, loaders, device, args)
    validation, targets = predict(model, loaders["validation"], device)
    temperature = fit_temperature(validation, targets)
    report = {"architecture": architecture, "seed": seed, "pretrained_weights": str(weights),
              "parameters": sum(parameter.numel() for parameter in model.parameters()),
              "validation_nll": nn.functional.cross_entropy(validation, targets).item()}
    for split in ("test", "real"):
        if split in loaders:
            logits, targets = predict(model, loaders[split], device)
            report[split] = metrics(logits, targets, temperature)
            report[split]["ece_before"] = metrics(logits, targets, 1)["ece"]
    report["grad_cam"] = grad_cam(model, layer, datasets["test"], args.explain, output, device)
    model.cpu().eval()
    torch.save(model.state_dict(), output / "classifier.pt")
    model_path = output / "breed-classifier.onnx"
    sample = datasets["test"][0][0].unsqueeze(0)
    torch.onnx.export(model, sample, str(model_path), input_names=["image"], output_names=["logits"],
                      opset_version=17, dynamo=False)
    options = ort.SessionOptions()
    options.intra_op_num_threads = 2
    session = ort.InferenceSession(str(model_path), options, providers=["CPUExecutionProvider"])
    inputs = {"image": sample.numpy()}
    with torch.inference_mode():
        np.testing.assert_allclose(session.run(None, inputs)[0], model(sample).numpy(), rtol=1e-3, atol=1e-4)
    latency = []
    for _ in range(30):
        start = time.perf_counter()
        session.run(None, inputs)
        latency.append((time.perf_counter() - start) * 1000)
    report.update(onnx_bytes=model_path.stat().st_size, cpu_median_ms=float(np.median(latency)),
                  cpu_p95_ms=float(np.percentile(latency, 95)))
    (output / "report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    (output / "breed-catalog.json").write_text(json.dumps([{"id": label} for label in labels]), encoding="utf-8")
    metadata = {"model": model_path.name, "backbone": architecture, "inputSize": 224,
                "mean": MEAN, "std": STD, "calibration": {"temperature": temperature}}
    (output / "model-metadata.json").write_text(json.dumps(metadata, indent=2), encoding="utf-8")
    comparison = {key: report[key] for key in (
        "architecture", "seed", "validation_nll", "cpu_median_ms", "cpu_p95_ms", "onnx_bytes"
    )}
    for split in ("test", "real"):
        if split in report:
            comparison[split] = {key: value for key, value in report[split].items() if key != "confusion_matrix"}
    return comparison


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--models", nargs="+", choices=ARCHITECTURES, default=list(ARCHITECTURES))
    parser.add_argument("--seeds", nargs="+", type=int, default=[0, 1, 2])
    parser.add_argument("--head-epochs", type=int, default=5)
    parser.add_argument("--fine-epochs", type=int, default=25)
    parser.add_argument("--batch-size", type=int, default=32)
    parser.add_argument("--workers", type=int, default=0)
    parser.add_argument("--explain", type=int, default=10)
    parser.add_argument("--device", choices=("cpu", "cuda"))
    parser.add_argument("--random-init", action="store_true", help="Skip downloading weights for smoke tests")
    parser.add_argument("--color-augmentation", action="store_true", help="Vary hue and sometimes remove color")
    parser.add_argument("--balance-classes", action="store_true", help="Sample minority breed labels more often")
    parser.add_argument("--require-sources", action="store_true",
                        help="Require source and label evidence for each photo and reject byte-identical copies")
    parser.add_argument("--baseline", type=Path, help="Path to the current DogLens ONNX bundle")
    args = parser.parse_args()
    if min(args.head_epochs, args.fine_epochs, args.workers, args.explain) < 0 or not (
        args.head_epochs + args.fine_epochs and args.batch_size > 0
    ):
        parser.error("Enter valid epoch, worker, batch and explanation counts")
    splits, labels = load_manifest(args.manifest, require_sources=args.require_sources)
    datasets = {
        split: DogPhotos(rows, labels, augment=split == "train", color_augmentation=args.color_augmentation)
        for split, rows in splits.items()
    }
    reports = [run(args, architecture, seed, datasets, labels)
               for architecture in args.models for seed in args.seeds]
    summaries = {}
    for architecture in args.models:
        runs = [report for report in reports if report["architecture"] == architecture]
        summaries[architecture] = {
            split: summarize_runs(runs, split)
            for split in ("test", "real") if split in runs[0]
        }
    comparison = {"labels": labels, "runs": reports, "summary": summaries}
    if args.baseline:
        comparison["baseline"] = evaluate_baseline(args.baseline, datasets, labels)
    (args.output / "comparison.json").write_text(json.dumps(comparison, indent=2), encoding="utf-8")


if __name__ == "__main__":
    main()
