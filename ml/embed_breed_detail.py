"""Extract pet-localized DINOv2 features and extend the labeled training set."""

import argparse
from hashlib import sha256
import io
import json
from pathlib import Path
from collections import defaultdict

import numpy as np
from PIL import Image, ImageOps
import pyarrow.parquet as pq

from embed_breed_images import (
    normalize, prepare_image, read_cats, read_dogs, read_other, read_oxford, read_wikidata, session,
)
from train_breed_profiles import label_index, label_lookup


DETECTOR_SIZE = 416
DETAIL_SIZE = 224
MEAN = np.array([.485, .456, .406], np.float32)
STD = np.array([.229, .224, .225], np.float32)
PET_THRESHOLD = .36


def anchors():
    cells = []
    strides = []
    for stride in (8, 16, 32):
        size = DETECTOR_SIZE // stride
        cells.extend((x, y) for y in range(size) for x in range(size))
        strides.extend([stride] * (size * size))
    return np.array(cells, np.float32), np.array(strides, np.float32)


GRID, STRIDES = anchors()


def detect(image, runner):
    ratio = DETECTOR_SIZE / max(image.size)
    scaled = image.resize(tuple(max(1, int(size * ratio)) for size in image.size), Image.Resampling.BILINEAR)
    canvas = Image.new("RGB", (DETECTOR_SIZE, DETECTOR_SIZE), (114, 114, 114))
    canvas.paste(scaled)
    rgb = np.asarray(canvas, np.float32)
    data = np.ascontiguousarray(rgb[:, :, ::-1].transpose(2, 0, 1)[None])
    outputs = runner.run(["output"], {"images": data})[0][0]
    pet_classes = outputs[:, [21, 20]]  # COCO dog, cat
    probs = outputs[:, 4] * pet_classes.max(axis=1)
    best = int(np.argmax(probs))
    confidence = float(probs[best])
    if confidence < PET_THRESHOLD:
        return image, -1, confidence
    cx, cy = (outputs[best, :2] + GRID[best]) * STRIDES[best] / ratio
    width, height = np.exp(outputs[best, 2:4]) * STRIDES[best] / ratio
    left = max(0, int(np.floor(cx - .61 * width)))
    top = max(0, int(np.floor(cy - .61 * height)))
    right = min(image.width, int(np.ceil(cx + .61 * width)))
    bottom = min(image.height, int(np.ceil(cy + .61 * height)))
    if right - left < 20 or bottom - top < 20:
        return image, -1, confidence
    return image.crop((left, top, right, bottom)), int(np.argmax(pet_classes[best])), confidence


def encode_detail(image, runner):
    ratio = DETAIL_SIZE / max(image.size)
    scaled = image.resize(tuple(max(1, int(size * ratio)) for size in image.size), Image.Resampling.BILINEAR)
    canvas = Image.new("RGB", (DETAIL_SIZE, DETAIL_SIZE), (123, 116, 104))
    canvas.paste(scaled, ((DETAIL_SIZE - scaled.width) // 2, (DETAIL_SIZE - scaled.height) // 2))
    rgb = (np.asarray(canvas, np.float32) / 255.0 - MEAN) / STD
    data = np.ascontiguousarray(rgb.transpose(2, 0, 1)[None])
    tokens = runner.run(["last_hidden_state"], {"pixel_values": data})[0][0]
    return normalize(tokens[0]), normalize(tokens[1:].mean(axis=0))


def extra_oxford(data):
    for path in sorted(data.glob("train-*.parquet")):
        parquet = pq.ParquetFile(path)
        metadata = json.loads(parquet.schema_arrow.metadata[b"huggingface"])
        names = metadata["info"]["features"]["label"]["names"]
        for batch in parquet.iter_batches(batch_size=32, columns=["image", "label"]):
            for row in batch.to_pylist():
                yield "oxford-train-extra", names[row["label"]], row["image"]["bytes"]


def stanford_train(path):
    parquet = pq.ParquetFile(path)
    metadata = json.loads(parquet.schema_arrow.metadata[b"huggingface"])
    names = metadata["info"]["features"]["label"]["names"]
    samples = defaultdict(list)
    for batch in parquet.iter_batches(batch_size=32, columns=["image", "label"]):
        for row in batch.to_pylist():
            data = row["image"]["bytes"]
            label = names[row["label"]]
            if label.startswith("n") and label[1:9].isdigit() and label[9:10] == "-":
                label = label[10:]
            samples[label].append((sha256(data).hexdigest(), data))
    for label, data in sorted(samples.items()):
        for _, image in sorted(data)[:50]:
            yield "stanford-train", label, image


def inputs(args):
    if args.extra_oxford:
        yield from extra_oxford(args.oxford)
    elif args.extra_cat:
        for _, label, data in read_cats(args.broad / "cat-breeds.zip", 26, 100):
            yield "cat-archive-extra", label, data
    elif args.stanford:
        yield from stanford_train(args.stanford)
    else:
        yield from read_dogs(args.broad)
        yield from read_cats(args.broad / "cat-breeds.zip")
        yield from read_oxford(args.oxford)
        yield from read_wikidata(args.broad)
        yield from read_other(args.nonpet)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--broad", required=True, type=Path)
    parser.add_argument("--oxford", required=True, type=Path)
    parser.add_argument("--detail", required=True, type=Path)
    parser.add_argument("--nonpet", type=Path)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--threads", type=int, default=3)
    extra = parser.add_mutually_exclusive_group()
    extra.add_argument("--extra-oxford", action="store_true")
    extra.add_argument("--extra-cat", action="store_true")
    extra.add_argument("--stanford", type=Path)
    parser.add_argument("--catalog", type=Path)
    args = parser.parse_args()

    extra_training = args.extra_oxford or args.extra_cat or args.stanford is not None
    if not extra_training and args.nonpet is None:
        parser.error("--nonpet is required for base embeddings")
    expected = set()
    for name in ("dog", "cat", "oxford", "wiki"):
        with np.load(args.broad / f"{name}-embeddings.npz", allow_pickle=False) as base:
            expected.update(base["digests"])
    seen = expected.copy() if extra_training else set()
    lookup = None
    if args.catalog:
        lookup = label_lookup(json.loads(args.catalog.read_text(encoding="utf-8"))["breeds"])

    detector = session(args.detail / "yolox_nano.onnx", args.threads)
    dino = session(args.detail / "dinov2-small-int8.onnx", args.threads)
    clip = session(args.broad / "vision_model_quantized.onnx", args.threads) if extra_training else None
    details, patches, detected, confidence = [], [], [], []
    digests, sources, labels, signatures, clip_features = [], [], [], [], []
    for origin, label, content in inputs(args):
        digest = sha256(content).hexdigest()
        if digest in seen or (not extra_training and origin != "nonpet-smoke" and digest not in expected):
            continue
        normalized_source = "cat-archive" if origin == "cat-archive-extra" else origin
        if lookup is not None and extra_training and label_index(normalized_source, label, lookup) is None:
            continue
        seen.add(digest)
        try:
            with Image.open(io.BytesIO(content)) as raw:
                image = ImageOps.exif_transpose(raw).convert("RGB")
                image.thumbnail((960, 960), Image.Resampling.BILINEAR)
                pet, kind, score = detect(image, detector)
                if score >= .57 and ((origin == "cat-archive-extra" and kind == 0)
                                     or (origin == "stanford-train" and kind == 1)):
                    continue
                detail, patch = encode_detail(pet, dino)
                if clip is not None:
                    tensor, signature = prepare_image(raw)
                    output = clip.run(["image_embeds"], {"pixel_values": tensor[None]})[0]
                    clip_features.append(normalize(output[0]))
                    signatures.append(signature)
        except (OSError, ValueError) as error:
            print(f"Skipping invalid {origin} image {digest[:12]}: {error}", flush=True)
            continue
        details.append(detail)
        patches.append(patch)
        detected.append(kind)
        confidence.append(score)
        digests.append(digest)
        labels.append(label)
        sources.append(origin)
        if len(details) % 300 == 0:
            print(f"Embedded {len(details)} images through {origin}", flush=True)

    args.out.parent.mkdir(parents=True, exist_ok=True)
    np.savez_compressed(args.out, details=np.stack(details), patches=np.stack(patches),
                        detected=np.array(detected), confidence=np.array(confidence, np.float32),
                        digests=digests, sources=sources, labels=labels,
                        signatures=signatures, vectors=np.asarray(clip_features, dtype=np.float32))
    print(f"Saved {len(details)} embeddings to {args.out}", flush=True)


if __name__ == "__main__":
    main()
