"""Cache labeled reference images for the breed encoder without shipping source photos."""

import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
from io import BytesIO
import json
from pathlib import Path
import random
from urllib.parse import urlparse

from PIL import Image

from fetch_dog_api import read_url


DOGS = "https://dog.ceo/api/breeds/list/all"
EXCLUDED = {"african", "dhole", "dingo", "mix", "gaddi", "greyhound/indian"}


def json_response(url):
    return json.loads(read_url(url))


def dog_sources():
    result = []
    for breed, varieties in json_response(DOGS)["message"].items():
        for name in [f"{breed}/{item}" for item in varieties] or [breed]:
            if breed not in EXCLUDED and name not in EXCLUDED:
                result.append((name, f"https://dog.ceo/api/breed/{name}/images"))
    return result


def listed_images(source):
    name, endpoint = source
    try:
        payload = json_response(endpoint)
    except (OSError, ValueError):
        return source, []
    urls = payload["message"] if payload.get("status") == "success" else []
    allowed = sorted({
        url for url in urls if urlparse(url).scheme == "https" and urlparse(url).hostname == "images.dog.ceo"
    })
    random.Random("petstore-breeds:" + name).shuffle(allowed)
    return source, allowed[:26]


def save_image(cache, name, url):
    destination = cache / (hashlib.sha256(url.encode()).hexdigest() + ".jpg")
    try:
        content = destination.read_bytes() if destination.exists() else read_url(url)
        with Image.open(BytesIO(content)) as image:
            if min(image.size) < 96:
                return None
            image.verify()
    except (OSError, SyntaxError, ValueError):
        return None
    if not destination.exists():
        destination.write_bytes(content)
    return {
        "source_label": name, "file": destination.name,
        "url": url, "sha256": hashlib.sha256(content).hexdigest(),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=Path, required=True)
    args = parser.parse_args()
    photos = args.cache / "photos"
    photos.mkdir(parents=True, exist_ok=True)
    sources = dog_sources()
    with ThreadPoolExecutor(max_workers=8) as executor:
        listings = list(executor.map(listed_images, sources))
    work = [(photos, name, url) for (name, _), urls in listings for url in urls]
    print(f"Found {len(work)} image URLs for {sum(bool(urls) for _, urls in listings)} source labels.", flush=True)
    records = []
    with ThreadPoolExecutor(max_workers=12) as executor:
        for index, result in enumerate(executor.map(lambda task: save_image(*task), work), 1):
            if result:
                records.append(result)
            if index % 400 == 0:
                print(f"Checked {index}/{len(work)} photos, kept {len(records)}.", flush=True)
    (args.cache / "references.json").write_text(json.dumps(records, indent=2) + "\n", encoding="utf-8")
    print(f"Cached {len(records)} verified photos.", flush=True)


if __name__ == "__main__":
    main()
