"""Convert Stanford Dogs' official MAT splits to the DogLens training manifest."""

import argparse
import csv
import json
import os
import random
import re
import xml.etree.ElementTree as ET
from collections import defaultdict
from pathlib import Path

from scipy.io import loadmat

DEFAULT_CATALOG = Path(__file__).resolve().parents[1] / "app/src/main/assets/recognition"
STANFORD_OVERRIDES = {
    "n02087046": None,  # Stanford's toy terrier class has no verified DogLens ID.
    "n02112706": "petit_brabancon",
    "n02115641": None,  # Dingo
    "n02115913": None,  # Dhole
    "n02116738": None,  # African wild dog
}


def official_images(path):
    return [str(item.item()) for item in loadmat(path)["file_list"].ravel()]


def bounding_box(annotation):
    if not annotation.is_file():
        return ""
    boxes = ET.parse(annotation).findall("./object/bndbox")
    if len(boxes) != 1:
        return ""
    x1, y1, x2, y2 = (int(boxes[0].findtext(key)) for key in ("xmin", "ymin", "xmax", "ymax"))
    return f"{max(0, x1 - 1)} {max(0, y1 - 1)} {x2} {y2}"


def normalized_name(name):
    return re.sub(r"[^a-z]", "", name.lower())


def catalog_mapping(catalog, groups):
    entries = json.loads((catalog / "breed-catalog.json").read_text(encoding="utf-8"))
    metadata = json.loads((catalog / "model-metadata.json").read_text(encoding="utf-8"))
    by_name = {normalized_name(name): entry["id"]
               for name, entry in zip(metadata["breeds"], entries, strict=True) if entry is not None}
    mapping = dict(STANFORD_OVERRIDES)
    for synset, images in groups.items():
        name = images[0].split("/")[0].split("-", 1)[1]
        if normalized_name(name) in by_name:
            mapping.setdefault(synset, by_name[normalized_name(name)])
    return mapping


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("dataset", type=Path, help="Directory with Images, Annotation and the two MAT lists")
    parser.add_argument("output", type=Path)
    parser.add_argument("--label-map", type=Path, help="Override the DogLens ID or null for Stanford synsets")
    parser.add_argument("--catalog", type=Path, default=DEFAULT_CATALOG)
    args = parser.parse_args()
    groups = defaultdict(list)
    for image in official_images(args.dataset / "train_list.mat"):
        groups[image.split("-", 1)[0]].append(image)
    mapping = catalog_mapping(args.catalog, groups)
    if args.label_map:
        mapping.update(json.loads(args.label_map.read_text(encoding="utf-8-sig")))
    test = official_images(args.dataset / "test_list.mat")
    missing = set(groups) - mapping.keys()
    if missing:
        parser.error(f"Missing DogLens IDs for: {', '.join(sorted(missing))}")
    rng = random.Random(0)
    rows = []
    for synset, images in sorted(groups.items()):
        if mapping[synset] is None:
            continue
        rng.shuffle(images)
        rows.extend((image, "validation" if i < 20 else "train") for i, image in enumerate(images))
    rows.extend((image, "test") for image in test if mapping[image.split("-", 1)[0]] is not None)
    with args.output.open("x", newline="", encoding="utf-8") as stream:
        writer = csv.writer(stream)
        writer.writerow(("image", "dog_id", "group_id", "split", "box"))
        for image, split in rows:
            source = (args.dataset / "Images" / image).absolute()
            try:
                path = os.path.relpath(source, args.output.parent)
            except ValueError:
                path = str(source)  # Windows cannot make a relative path between drives.
            annotation = args.dataset / "Annotation" / Path(image).with_suffix("")
            writer.writerow((path, mapping[image.split("-", 1)[0]], f"stanford/{image}", split,
                             bounding_box(annotation)))


if __name__ == "__main__":
    main()
