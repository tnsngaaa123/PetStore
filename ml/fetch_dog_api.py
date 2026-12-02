"""Download a reproducible sample of additional dog breeds from Dog API."""

import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
from io import BytesIO
import json
from pathlib import Path
import random
import urllib.error
import urllib.request

from PIL import Image


API = "https://dog.ceo/api/breed"
BREEDS = {
    "corgi": ("Chó Corgi", ("pembroke", "corgi/cardigan")),
    "poodle": ("Chó Poodle", ("poodle",)),
    "golden_retriever": ("Chó Golden Retriever", ("retriever/golden",)),
    "labrador": ("Chó Labrador", ("labrador",)),
    "husky": ("Chó Husky", ("husky",)),
    "malamute": ("Chó Alaska Malamute", ("malamute",)),
    "german_shepherd": ("Chó Béc-giê Đức", ("german/shepherd",)),
    "shih_tzu": ("Chó Shih Tzu", ("shihtzu",)),
}


def read_url(url):
    for attempt in range(2):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "PetStore2-ML/1.1"})
            with urllib.request.urlopen(request, timeout=15) as response:
                return response.read()
        except (urllib.error.URLError, TimeoutError):
            if attempt == 1:
                raise


def save_image(data, breed, url):
    try:
        content = read_url(url)
        with Image.open(BytesIO(content)) as image:
            image.verify()
    except (OSError, SyntaxError):
        return None
    digest = hashlib.sha256(content).hexdigest()
    name = f"{breed}/{digest}.jpg"
    (data / name).write_bytes(content)
    return {"breed": breed, "file": name, "url": url, "sha256": digest}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data", required=True, type=Path)
    args = parser.parse_args()
    samples = {}
    for breed, (_, endpoints) in BREEDS.items():
        urls = set()
        for endpoint in endpoints:
            payload = json.loads(read_url(f"{API}/{endpoint}/images"))
            if payload["status"] != "success":
                raise ValueError(f"Dog API returned an error for {endpoint}")
            urls.update(url for url in payload["message"] if url.startswith("https://images.dog.ceo/"))
        candidates = sorted(urls)
        random.Random(1691).shuffle(candidates)
        samples[breed] = candidates[:135]

    records, seen = [], set()
    with ThreadPoolExecutor(max_workers=10) as executor:
        for breed, urls in samples.items():
            (args.data / breed).mkdir(parents=True, exist_ok=True)
            tasks = [executor.submit(save_image, args.data, breed, url) for url in urls]
            selected = []
            for task in tasks:
                item = task.result()
                if item and item["sha256"] not in seen:
                    selected.append(item)
                    seen.add(item["sha256"])
            if len(selected) < 75:
                raise ValueError(f"Only downloaded {len(selected)} usable images for {breed}")
            selected = selected[:120]
            print(f"{breed}: {len(selected)} images", flush=True)
            for index, item in enumerate(selected):
                item["split"] = "test" if index < 24 else "train"
            records.extend(selected)
    manifest = {"api": API, "images": records}
    (args.data / "dog-api.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
