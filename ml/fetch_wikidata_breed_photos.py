"""Fetch Wikimedia Commons images linked to named breed entries on Wikidata."""

import argparse
from collections import defaultdict
import hashlib
from io import BytesIO
import json
from pathlib import Path, PurePosixPath
import time
from urllib.parse import unquote, urlencode, urlparse
from urllib.request import Request, urlopen

from PIL import Image

from prepare_breed_catalog import key


QUERY = "https://query.wikidata.org/sparql"
COMMONS = "https://commons.wikimedia.org/w/api.php"
AGENT = "PetStore2BreedResearch/1.2 (Wikidata breed image references, local training)"
TYPES = {"dog": "Q39367", "cat": "Q43577"}
NON_PHOTO_WORDS = ("painting", "drawing", "illustration", "coat of arms", "stamp", "logo")


def fetch(url):
    with urlopen(Request(url, headers={"User-Agent": AGENT}), timeout=18) as response:
        return response.read()


def query_breeds(cache, species):
    path = cache / f"wiki-{species}.json"
    if not path.exists():
        query = (
            "SELECT ?breed ?name ?image WHERE { "
            f"?breed wdt:P31 wd:{TYPES[species]}; rdfs:label ?name; wdt:P18 ?image. "
            "FILTER(LANG(?name)='en') } ORDER BY ?breed"
        )
        path.write_bytes(fetch(QUERY + "?" + urlencode({"query": query, "format": "json"})))
    return json.loads(path.read_text(encoding="utf-8"))["results"]["bindings"]


def image_urls(titles):
    params = {
        "action": "query", "prop": "imageinfo", "iiprop": "url|mime",
        "iiurlwidth": 330, "format": "json", "formatversion": 2, "titles": "|".join(titles),
    }
    response = json.loads(fetch(COMMONS + "?" + urlencode(params)))
    result = {}
    for page in response.get("query", {}).get("pages", []):
        metadata = page.get("imageinfo", [])
        if metadata:
            info = metadata[0]
            if info.get("mime") in {"image/jpeg", "image/png", "image/webp"}:
                result[page["title"]] = info.get("thumburl", info["url"])
    return result


def save_image(task):
    directory, breed_id, entity, title, url = task
    if urlparse(url).hostname != "upload.wikimedia.org":
        return None
    destination = directory / (hashlib.sha256(title.encode()).hexdigest() + ".jpg")
    try:
        content = destination.read_bytes() if destination.exists() else fetch(url)
        with Image.open(BytesIO(content)) as image:
            if min(image.size) < 100:
                return None
            image.verify()
    except (OSError, SyntaxError, ValueError):
        return None
    if not destination.exists():
        destination.write_bytes(content)
    return {"breed_id": breed_id, "wikidata": entity, "commons_title": title,
            "file": destination.name, "sha256": hashlib.sha256(content).hexdigest()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=Path, required=True)
    parser.add_argument("--catalog", type=Path, required=True)
    args = parser.parse_args()
    photos = args.cache / "wiki-photos"
    photos.mkdir(parents=True, exist_ok=True)
    breeds = json.loads(args.catalog.read_text(encoding="utf-8"))["breeds"]
    missing = {(breed["species"], key(name)): breed["id"]
               for breed in breeds if breed.get("reference_photos", 0) < 4
               for name in [breed["name"], *breed["aliases"]]}
    candidates = defaultdict(dict)
    for species in TYPES:
        for record in query_breeds(args.cache, species):
            breed_id = missing.get((species, key(record["name"]["value"])))
            filename = unquote(record["image"]["value"].split("Special:FilePath/")[-1]).replace("_", " ")
            if not breed_id or any(word in filename.casefold() for word in NON_PHOTO_WORDS):
                continue
            if PurePosixPath(filename).suffix.lower() not in {".jpg", ".jpeg", ".png", ".webp"}:
                continue
            candidates[breed_id]["File:" + filename] = record["breed"]["value"]
    selected = [(breed_id, entity, title)
                for breed_id, choices in sorted(candidates.items())
                for title, entity in sorted(choices.items())[:3]]
    print(f"Matched {len(selected)} Commons images to {len(candidates)} breeds.", flush=True)
    jobs = []
    for start in range(0, len(selected), 30):
        batch = selected[start:start + 30]
        try:
            urls = image_urls([title for _, _, title in batch])
        except (OSError, ValueError):
            continue
        jobs.extend((photos, breed, entity, title, urls[title])
                    for breed, entity, title in batch if title in urls)
    records = []
    for index, job in enumerate(jobs, 1):
        result = save_image(job)
        if result:
            records.append(result)
        if index % 40 == 0:
            print(f"Checked {index}/{len(jobs)} files, kept {len(records)}.", flush=True)
        time.sleep(.3)
    (args.cache / "wikidata-references.json").write_text(json.dumps(records, indent=2) + "\n", encoding="utf-8")
    print(f"Kept {len(records)} Commons photos for {len({item['breed_id'] for item in records})} breeds.", flush=True)


if __name__ == "__main__":
    main()
