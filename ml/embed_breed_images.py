"""Build a local cache of CLIP embeddings from Dog API, Oxford and labeled cat photos."""

import argparse
from collections import defaultdict
import hashlib
from io import BytesIO
from itertools import islice
import json
from pathlib import Path, PurePosixPath
import random
import zipfile

import numpy as np
import onnxruntime as ort
from PIL import Image, ImageOps
import pyarrow.parquet as pq


SIZE = 224
MEAN = np.asarray([0.48145466, 0.4578275, 0.40821073], dtype=np.float32)
STD = np.asarray([0.26862954, 0.26130258, 0.27577711], dtype=np.float32)
PHOTO_SUFFIXES = {".jpg", ".jpeg", ".png", ".webp"}


def session(path, threads):
    options = ort.SessionOptions()
    options.intra_op_num_threads = threads
    options.inter_op_num_threads = 1
    options.log_severity_level = 3
    return ort.InferenceSession(path, sess_options=options, providers=["CPUExecutionProvider"])


def normalize(vectors):
    norm = np.linalg.norm(vectors, axis=-1, keepdims=True)
    return vectors / np.maximum(norm, 1e-8)


def prepare_image(image):
    photo = ImageOps.exif_transpose(image).convert("RGB")
    grey = np.asarray(photo.convert("L").resize((9, 8), Image.Resampling.BILINEAR))
    signature = np.packbits(grey[:, 1:] > grey[:, :-1]).tobytes().hex()
    cropped = ImageOps.fit(photo, (SIZE, SIZE), Image.Resampling.BICUBIC)
    tensor = (np.asarray(cropped, dtype=np.float32) / np.float32(255) - MEAN) / STD
    return tensor.transpose(2, 0, 1), signature


def read_dogs(data):
    for item in json.loads((data / "references.json").read_text(encoding="utf-8")):
        content = (data / "photos" / item["file"]).read_bytes()
        if hashlib.sha256(content).hexdigest() != item["sha256"]:
            raise ValueError(f"Dog API photo checksum differs for {item['file']}")
        yield "dog-api", item["source_label"], content


def read_cats(path, first=0, stop=26):
    with zipfile.ZipFile(path) as archive:
        groups = defaultdict(list)
        for entry in archive.namelist():
            name = PurePosixPath(entry)
            if len(name.parts) >= 2 and name.suffix.lower() in PHOTO_SUFFIXES and not name.name.startswith("."):
                groups[name.parent.name].append(entry)
        for name, entries in sorted(groups.items()):
            entries.sort()
            random.Random("petstore-cat:" + name).shuffle(entries)
            for entry in islice(entries, first, stop):
                yield "cat-archive", name, archive.read(entry)


def read_oxford(data):
    for split in ("train", "test"):
        paths = sorted(data.glob(split + "-*.parquet"))
        if not paths:
            raise ValueError(f"Missing Oxford {split} Parquet files")
        for path in paths:
            parquet = pq.ParquetFile(path)
            metadata = json.loads(parquet.schema_arrow.metadata[b"huggingface"])
            names = metadata["info"]["features"]["label"]["names"]
            groups = defaultdict(list)
            for batch in parquet.iter_batches(batch_size=48, columns=["image", "image_id", "label"]):
                for row in batch.to_pylist():
                    key = hashlib.sha256(str(row["image_id"]).encode()).digest()
                    groups[names[row["label"]]].append((key, row["image"]["bytes"]))
            for name, images in sorted(groups.items()):
                images.sort(key=lambda item: item[0])
                for _, content in images[:20 if split == "train" else 16]:
                    yield "oxford-" + split, name, content


def read_other(path):
    for photo in sorted(path.glob("*.jpg")):
        yield "nonpet-smoke", photo.stem, photo.read_bytes()


def read_wikidata(path):
    items = json.loads((path / "wikidata-references.json").read_text(encoding="utf-8"))
    for item in items:
        content = (path / "wiki-photos" / item["file"]).read_bytes()
        if hashlib.sha256(content).hexdigest() != item["sha256"]:
            raise ValueError(f"Wikimedia photo checksum differs for {item['file']}")
        yield "wikidata", item["breed_id"], content


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    sources = parser.add_mutually_exclusive_group(required=True)
    sources.add_argument("--dog-data", type=Path)
    sources.add_argument("--cat-data", type=Path)
    sources.add_argument("--oxford-data", type=Path)
    sources.add_argument("--other-data", type=Path)
    sources.add_argument("--wiki-data", type=Path)
    parser.add_argument("--threads", type=int, default=4)
    args = parser.parse_args()
    if args.dog_data:
        images = read_dogs(args.dog_data)
    elif args.cat_data:
        images = read_cats(args.cat_data)
    elif args.oxford_data:
        images = read_oxford(args.oxford_data)
    elif args.wiki_data:
        images = read_wikidata(args.wiki_data)
    else:
        images = read_other(args.other_data)

    vision = session(args.model, args.threads)
    batch = []
    embeddings, sources, labels, digests, signatures = [], [], [], [], []
    seen = set()
    for origin, label, content in images:
        digest = hashlib.sha256(content).hexdigest()
        if digest in seen:
            continue
        try:
            with Image.open(BytesIO(content)) as image:
                pixels, signature = prepare_image(image)
        except (OSError, SyntaxError, ValueError):
            continue
        seen.add(digest)
        batch.append(pixels)
        sources.append(origin)
        labels.append(label)
        digests.append(digest)
        signatures.append(signature)
        if len(batch) == 12:
            embeddings.append(vision.run(["image_embeds"], {"pixel_values": np.stack(batch)})[0])
            batch.clear()
        if len(labels) % 240 == 0:
            print(f"Encoded {len(labels)} photos from {origin}", flush=True)
    if batch:
        embeddings.append(vision.run(["image_embeds"], {"pixel_values": np.stack(batch)})[0])
    if not embeddings:
        raise ValueError("No readable images were found")
    vectors = normalize(np.concatenate(embeddings).astype(np.float32))
    if vectors.shape != (len(labels), 512) or not np.isfinite(vectors).all():
        raise ValueError("Unexpected image embedding dimensions")
    np.savez_compressed(args.out, vectors=vectors, sources=sources, labels=labels,
                        digests=digests, signatures=signatures)
    print(f"Saved {len(vectors)} image embeddings covering {len(set(labels))} source labels.", flush=True)


if __name__ == "__main__":
    main()
