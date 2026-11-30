import json
from math import exp
from functools import cached_property
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image


class NoMatch(Exception):
    pass


class DogRecognition:
    detector_size = 640
    dog_class_index = 16
    dog_threshold = 0.45
    breed_threshold = 0.65
    breed_margin = 0.15

    def __init__(self, detector_path: Path, catalog_dir: Path, classifier_dir: Path | None = None):
        options = ort.SessionOptions()
        options.intra_op_num_threads = 2
        options.inter_op_num_threads = 1
        providers = ["CPUExecutionProvider"]
        self.detector = ort.InferenceSession(str(detector_path), options, providers=providers)
        self.fallback_path = catalog_dir / "yolox_m.onnx"
        self.mastiff_metadata_path = catalog_dir / "mastiff-specialist.json"
        classifier_dir = classifier_dir or catalog_dir
        metadata = json.loads((classifier_dir / "model-metadata.json").read_text(encoding="utf-8"))
        self.classifier = ort.InferenceSession(str(classifier_dir / metadata["model"]), options, providers=providers)
        self.dachshund_vision = ort.InferenceSession(
            str(catalog_dir / "clip-dachshund-vision.onnx"), options, providers=providers
        )
        self.dachshund_head = json.loads((catalog_dir / "dachshund-head.json").read_text(encoding="utf-8"))
        self.dachshund_weights = np.array(self.dachshund_head["weights"], np.float64)
        self.catalog = json.loads((classifier_dir / "breed-catalog.json").read_text(encoding="utf-8"))
        self.temperature = float(metadata["calibration"]["temperature"])
        self.detector_input = self.detector.get_inputs()[0].name
        self.classifier_input = self.classifier.get_inputs()[0].name
        self.dachshund_input = self.dachshund_vision.get_inputs()[0].name
        grids, strides = [], []
        for stride in (8, 16, 32):
            y, x = np.mgrid[:self.detector_size // stride, :self.detector_size // stride]
            grids.append(np.stack((x, y), axis=-1).reshape(-1, 2))
            strides.append(np.full(x.size, stride, dtype=np.float32))
        self.grid = np.concatenate(grids).astype(np.float32)
        self.stride = np.concatenate(strides)

    @cached_property
    def fallback_detector(self):
        if not self.fallback_path.is_file():
            return None
        options = ort.SessionOptions()
        options.intra_op_num_threads = 2
        return ort.InferenceSession(str(self.fallback_path), options, providers=["CPUExecutionProvider"])

    def find_dog(self, image: Image.Image, detector=None, content_size=640) -> tuple[float, float, float, float] | None:
        size = self.detector_size
        ratio = content_size / max(image.size)
        scaled_width = max(1, int(image.width * ratio))
        scaled_height = max(1, int(image.height * ratio))
        rgb = np.asarray(image.resize((scaled_width, scaled_height), Image.Resampling.BILINEAR))
        padded = np.full((size, size, 3), 114, dtype=np.uint8)
        padded[:scaled_height, :scaled_width] = rgb[:, :, ::-1]
        tensor = np.ascontiguousarray(padded.transpose(2, 0, 1)[None], dtype=np.float32)
        model = self.detector if detector is None else detector
        input_name = self.detector_input if detector is None else model.get_inputs()[0].name
        predictions = model.run(None, {input_name: tensor})[0][0]
        classes = predictions[:, 5:]
        # Each candidate must be identified as a dog by the detector itself.
        dog_scores = predictions[:, 4] * classes[:, self.dog_class_index]
        candidates = np.flatnonzero(
            (classes.argmax(axis=1) == self.dog_class_index) & (dog_scores >= self.dog_threshold)
        )
        for index in candidates[np.argsort(-dog_scores[candidates])]:
            center = (predictions[index, :2] + self.grid[index]) * self.stride[index]
            half_size = np.exp(predictions[index, 2:4]) * self.stride[index] / 2
            scale = np.array([scaled_width / image.width, scaled_height / image.height])
            low = np.clip((center - half_size) / scale, 0, image.size)
            high = np.clip((center + half_size) / scale, 0, image.size)
            if np.isfinite(low).all() and np.isfinite(high).all() and (high - low).min() >= 24:
                return float(low[0]), float(low[1]), float(high[0]), float(high[1])
        return None

    def detect_dog(self, image: Image.Image) -> tuple[float, float, float, float]:
        box = self.find_dog(image)
        if box is not None:
            return box

        # Retry at a closer scale with overlapping crops, using the same dog threshold.
        width, height = image.size
        landscape = width >= height
        crop_width = round(width * (.55 if landscape else .8))
        crop_height = round(height * (.8 if landscape else .55))
        if min(crop_width, crop_height) >= 24:
            for position in (.55, .45):
                left = round(width * (position if landscape else .4) - crop_width / 2)
                top = round(height * (.4 if landscape else position) - crop_height / 2)
                with image.crop((left, top, left + crop_width, top + crop_height)) as crop:
                    box = self.find_dog(crop)
                if box is not None:
                    x1, y1, x2, y2 = box
                    return x1 + left, y1 + top, x2 + left, y2 + top
        if self.fallback_detector is not None:
            for content_size in (640, 512):
                box = self.find_dog(image, self.fallback_detector, content_size)
                if box is not None:
                    return box
        raise NoMatch("no_dog")

    def classify(self, image: Image.Image, box: tuple[float, float, float, float]):
        rgb = self.classification_crop(image, box, 1.18)
        dachshund = self.classify_dachshund(rgb)
        if dachshund is not None:
            return dachshund

        scores = self.breed_scores(rgb)
        best = int(scores.argmax())
        match = self.catalog[best]
        if match is None:
            raise NoMatch("uncertain_breed")
        if self.has_breed_match(scores, best):
            return self.ranked_match(scores)

        if scores[best] >= 0.35 and self.score_margin(scores, best) >= self.breed_margin:
            tight_scores = self.breed_scores(self.classification_crop(image, box, 1.0))
            if (
                tight_scores.argmax() == best and tight_scores[best] >= 0.80
                and self.has_breed_match(tight_scores, best)
            ):
                combined = (scores + tight_scores) / 2
                if self.has_breed_match(combined, best):
                    return self.ranked_match(combined)
        mastiff = self.confirm_tibetan_mastiff(image, box, rgb, scores)
        if mastiff is not None:
            return mastiff
        raise NoMatch("uncertain_breed")

    @cached_property
    def mastiff_specialist(self):
        if not self.mastiff_metadata_path.is_file():
            return None
        metadata = json.loads(self.mastiff_metadata_path.read_text(encoding="utf-8"))
        options = ort.SessionOptions()
        options.intra_op_num_threads = 2
        model = ort.InferenceSession(str(self.mastiff_metadata_path.with_name(metadata["model"])),
                                     options, providers=["CPUExecutionProvider"])
        return model, metadata

    def confirm_tibetan_mastiff(self, image, box, rgb, general_scores):
        dog_id = "tibetan_mastiff"
        candidates = np.argsort(-general_scores, kind="stable")[:2]
        if not any(self.catalog[i] and self.catalog[i]["id"] == dog_id and general_scores[i] >= .12
                   for i in candidates) or self.mastiff_specialist is None:
            return None
        model, metadata = self.mastiff_specialist
        index = metadata["labels"].index(dog_id)
        scores = [self.breed_scores(crop, model=model, temperature=metadata["temperature"],
                                   label_count=len(metadata["labels"]))[index]
                  for crop in (rgb, self.classification_crop(image, box, 1.0))]
        if min(scores) < .90:
            return None
        return {"dogId": dog_id, "confidence": min(99, round(float(min(scores)) * 100))}

    def ranked_match(self, scores: np.ndarray):
        candidates = []
        seen = set()
        for index in np.argsort(-scores, kind="stable"):
            match = self.catalog[index]
            if match is None or match["id"] in seen:
                continue
            seen.add(match["id"])
            candidates.append({"dogId": match["id"], "confidence": min(99, round(float(scores[index]) * 100))})
            if len(candidates) == 3:
                break
        return {**candidates[0], "candidates": candidates}

    @staticmethod
    def classification_crop(image: Image.Image, box: tuple[float, float, float, float], context_scale: float):
        x1, y1, x2, y2 = box
        side = max(x2 - x1, y2 - y1) * context_scale
        left = (x1 + x2 - side) / 2
        top = (y1 + y2 - side) / 2
        # Keep the full detected region, including ears or paws close to the edges.
        crop = image.transform(
            (224, 224), Image.Transform.EXTENT, (left, top, left + side, top + side),
            resample=Image.Resampling.BILINEAR, fillcolor=(114, 114, 114),
        )
        return np.asarray(crop, dtype=np.float32) / 255

    def breed_scores(self, rgb: np.ndarray, model=None, temperature=None, label_count=None) -> np.ndarray:
        rgb = (rgb - np.array([.485, .456, .406], np.float32)) / np.array([.229, .224, .225], np.float32)
        tensor = np.ascontiguousarray(rgb.transpose(2, 0, 1)[None])
        session = self.classifier if model is None else model
        input_name = self.classifier_input if model is None else model.get_inputs()[0].name
        logits = session.run(None, {input_name: tensor})[0][0]
        if len(logits) != (label_count or len(self.catalog)) or not np.isfinite(logits).all():
            raise RuntimeError("Invalid classifier output")
        weights = np.exp((logits - logits.max()) / (self.temperature if temperature is None else temperature))
        return weights / weights.sum()

    @staticmethod
    def score_margin(scores: np.ndarray, best: int) -> float:
        return float(scores[best] - np.partition(scores, -2)[-2])

    def has_breed_match(self, scores: np.ndarray, best: int) -> bool:
        return scores[best] >= self.breed_threshold and self.score_margin(scores, best) >= self.breed_margin

    def classify_dachshund(self, rgb: np.ndarray):
        rgb = (rgb - np.array([.48145466, .4578275, .40821073], np.float32)) / np.array(
            [.26862954, .26130258, .27577711], np.float32
        )
        tensor = np.ascontiguousarray(rgb.transpose(2, 0, 1)[None])
        vector = self.dachshund_vision.run(None, {self.dachshund_input: tensor})[0][0].astype(np.float64)
        if vector.shape != self.dachshund_weights.shape or not np.isfinite(vector).all():
            raise RuntimeError("Invalid Dachshund embedding")
        norm = np.linalg.norm(vector)
        if norm <= 0:
            return None
        score = float(vector @ self.dachshund_weights / norm)
        head = self.dachshund_head
        if score < head["minimumScore"]:
            return None
        log_odds = score * head["calibrationScale"] + head["calibrationBias"]
        return {"dogId": head["dogId"], "confidence": min(99, round(100 / (1 + exp(-log_odds))))}

    def recognize(self, image: Image.Image):
        return self.classify(image, self.detect_dog(image))
