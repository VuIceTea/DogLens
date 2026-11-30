"""Compare DogLens recognition bundles end to end on held-out photos."""

import argparse
import csv
import json
import random
from collections import Counter, defaultdict
from pathlib import Path

from PIL import Image, ImageOps

from .inference import DogRecognition, NoMatch


def load_cases(manifest, limit):
    with manifest.open(encoding="utf-8-sig", newline="") as stream:
        grouped = defaultdict(list)
        for row in csv.DictReader(stream):
            if row["split"] in {"test", "real"}:
                grouped[row["split"], row["dog_id"]].append((manifest.parent / row["image"], row["dog_id"]))
    rng = random.Random(0)
    cases = defaultdict(list)
    for (split, _), photos in sorted(grouped.items()):
        if limit and len(photos) > limit:
            photos = rng.sample(photos, limit)
        cases[split].extend(photos)
    return cases


def evaluate(detector, classifiers, cases):
    counts = {name: Counter() for name in classifiers}
    detected = 0
    for path, expected_id in cases:
        with Image.open(path) as source:
            image = ImageOps.exif_transpose(source).convert("RGB")
        image.thumbnail((1600, 1600))
        try:
            box = detector.detect_dog(image)
        except NoMatch:
            continue
        detected += 1
        for name, classifier in classifiers.items():
            try:
                result = classifier.classify(image, box)
            except NoMatch:
                continue
            counts[name]["accepted"] += 1
            if result["dogId"] == expected_id:
                counts[name]["correct"] += 1
    return {
        "images": len(cases),
        "dog_detected": detected,
        "models": {
            name: {
                "accepted": result["accepted"],
                "correct": result["correct"],
                "wrong": result["accepted"] - result["correct"],
                "accuracy_on_accepted": result["correct"] / result["accepted"] if result["accepted"] else None,
            }
            for name, result in counts.items()
        },
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("--assets", type=Path, default=Path("app/src/main/assets/recognition"))
    parser.add_argument("--per-breed", type=int, default=0, help="Use a fixed random sample per breed and split")
    parser.add_argument("--negatives", type=Path, help="Directory of photos with no dogs, or with unsupported breeds")
    args = parser.parse_args()
    if args.per_breed < 0:
        parser.error("--per-breed must be nonnegative")
    cases = load_cases(args.manifest, args.per_breed)
    if not cases:
        parser.error("The manifest has no test or real photos")
    if args.negatives:
        cases["negative"] = [(path, None) for path in sorted(args.negatives.rglob("*"))
                             if path.suffix.lower() in {".jpg", ".jpeg", ".png", ".webp"}]
    detector = args.assets / "yolox_s.onnx"
    current = DogRecognition(detector, args.assets)
    candidate = DogRecognition(detector, args.assets, args.candidate)
    for split, photos in cases.items():
        report = evaluate(current, {"current": current, "candidate": candidate}, photos)
        print(json.dumps({split: report}, indent=2), flush=True)


if __name__ == "__main__":
    main()
