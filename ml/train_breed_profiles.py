"""Train image reference profiles and evaluate the entire PetStore breed vocabulary."""

import argparse
from collections import Counter, defaultdict
import hashlib
import json
from pathlib import Path
import random
import shutil

import numpy as np
from tokenizers import Tokenizer

from embed_breed_images import SIZE, normalize, session
from prepare_breed_catalog import key


DOG_API_NAMES = {
    "airedale": "Airedale Terrier", "appenzeller": "Appenzell Cattle Dog",
    "bakharwal/indian": "Bakharwal Dog", "bluetick": "Bluetick Coonhound",
    "bouvier": "Bouvier des Flandres", "brabancon": "Petit Brabançon",
    "bulldog/boston": "Boston Terrier", "cattledog/australian": "Australian Cattle Dog",
    "chippiparai/indian": "Chippiparai", "chow": "Chow Chow", "clumber": "Clumber Spaniel",
    "corgi/cardigan": "Welsh Corgi Cardigan", "entlebucher": "Entlebucher Mountain Dog",
    "groenendael": "Belgian Sheepdog", "hound/english": "English Foxhound",
    "hound/walker": "Treeing Walker Coonhound", "kelpie": "Australian Kelpie",
    "labrador": "Labrador Retriever", "leonberg": "Leonberger", "lhasa": "Lhasa Apso",
    "malamute": "Alaskan Malamute", "malinois": "Belgian Malinois",
    "mountain/swiss": "Greater Swiss Mountain Dog", "mudhol/indian": "Mudhol Hound",
    "ovcharka/caucasian": "Caucasian Shepherd Dog", "pariah/indian": "Indian Pariah Dog",
    "pembroke": "Welsh Corgi Pembroke", "pointer/german": "German Shorthaired Pointer",
    "pointer/germanlonghair": "German Longhaired Pointer", "pyrenees": "Great Pyrenees",
    "rajapalayam/indian": "Rajapalayam", "redbone": "Redbone Coonhound",
    "retriever/chesapeake": "Chesapeake Bay Retriever", "retriever/curly": "Curly Coated Retriever",
    "segugio/italian": "Segugio Italiano", "sheepdog/english": "Old English Sheepdog",
    "spaniel/blenheim": "English Toy Spaniel", "spaniel/irish": "Irish Water Spaniel",
    "spaniel/japanese": "Japanese Chin", "spaniel/welsh": "Welsh Springer Spaniel",
    "spitz/indian": "Indian Spitz", "springer/english": "English Springer Spaniel",
    "terrier/american": "American Staffordshire Terrier", "terrier/andalusian": "Andalusian Terrier",
    "terrier/dandie": "Dandie Dinmont Terrier", "terrier/westhighland": "West Highland White Terrier",
    "tervuren": "Belgian Tervuren", "waterdog/spanish": "Spanish Water Dog",
}
AMBIGUOUS_DOG_API = {
    "cavapoo", "cockapoo", "coonhound", "eskimo", "labradoodle", "mastiff/indian",
    "puggle", "sheepdog/indian", "terrier/fox", "terrier/patterdale", "terrier/toy",
}
STANFORD_NAMES = {
    "american staffordshire terrier": "American Staffordshire Terrier",
    "black and tan coonhound": "Black and Tan Coonhound",
    "blenheim spaniel": "English Toy Spaniel",
    "boston bull": "Boston Terrier",
    "basset": "Basset Hound",
    "bluetick": "Bluetick Coonhound",
    "cardigan": "Welsh Corgi Cardigan",
    "english springer": "English Springer Spaniel",
    "french bulldog": "French Bulldog",
    "groenendael": "Belgian Sheepdog",
    "irish wolfhound": "Irish Wolfhound",
    "japanese spaniel": "Japanese Chin",
    "labrador retriever": "Labrador Retriever",
    "maltese dog": "Maltese",
    "mexican hairless": "Xoloitzcuintle",
    "pembroke": "Welsh Corgi Pembroke",
    "pekinese": "Pekingese",
    "redbone": "Redbone Coonhound",
    "standard poodle": "Poodle",
    "miniature poodle": "Poodle",
    "toy poodle": "Poodle",
    "toy terrier": "English Toy Terrier",
    "walker hound": "Treeing Walker Coonhound",
    "welsh springer spaniel": "Welsh Springer Spaniel",
}
OXFORD_CATS = {
    "abyssinian", "bengal", "birman", "bombay", "british_shorthair", "egyptian_mau",
    "maine_coon", "persian", "ragdoll", "russian_blue", "siamese", "sphynx",
}
COARSE_PROMPTS = [
    ["a photo of a domestic pet dog", "a photo of a puppy", "a close-up photo of a dog's face"],
    ["a photo of a domestic pet cat", "a photo of a kitten", "a close-up photo of a cat's face"],
    ["a photo of a person", "a human portrait"],
    ["a photo of a product on a table", "a photo of pet supplies, a collar, or packaged pet food"],
    ["a photo of a room or a landscape", "a photo of a plant or a vehicle"],
    ["a photo of a rabbit, a bird, or a different small pet", "a photo of a farm or wild animal"],
]
ENCODER_REVISION = "Xenova/clip-vit-base-patch32@d15189d"


def label_lookup(breeds):
    lookup = {}
    for index, breed in enumerate(breeds):
        lookup[breed["species"], key(breed["name"])] = index
    for index, breed in enumerate(breeds):
        for alias in breed["aliases"]:
            lookup.setdefault((breed["species"], key(alias)), index)
    return lookup


def label_index(source, label, lookup):
    if source == "dog-api":
        if label in AMBIGUOUS_DOG_API:
            return None
        candidate = "Poodle" if label.startswith("poodle/") else DOG_API_NAMES.get(label, label)
        for name in (candidate, " ".join(label.split("/")[::-1])):
            if ("dog", key(name)) in lookup:
                return lookup["dog", key(name)]
        return None
    if source == "cat-archive":
        aliases = {"Canadian Hairless": "Sphynx", "Sphynx - Hairless Cat": "Sphynx"}
        return lookup.get(("cat", key(aliases.get(label, label))))
    if source == "stanford-train":
        normalized = label.lower().replace("_", " ").replace("-", " ").strip()
        return lookup.get(("dog", key(STANFORD_NAMES.get(normalized, DOG_API_NAMES.get(normalized, normalized)))))
    species = "cat" if label in OXFORD_CATS else "dog"
    name = "German Shorthaired Pointer" if label == "german_shorthaired" else label
    return lookup.get((species, key(name)))


def split_features(paths, breeds, include_digest=False):
    lookup = label_lookup(breeds)
    ids = {breed["id"]: index for index, breed in enumerate(breeds)}
    all_records = []
    for path in paths:
        with np.load(path, allow_pickle=False) as archive:
            for vector, source, label, digest, signature in zip(
                archive["vectors"], archive["sources"], archive["labels"], archive["digests"], archive["signatures"]
            ):
                all_records.append((source, label, digest, signature, vector))
    groups = defaultdict(list)
    seen, signatures = set(), defaultdict(list)
    rejected = set()
    negatives = []
    priority = {"oxford-test": 0, "oxford-train": 1, "dog-api": 2, "cat-archive": 3,
                "wikidata": 4, "nonpet-smoke": 5}
    for source, label, digest, signature, vector in sorted(all_records, key=lambda row: priority[row[0]]):
        if source == "nonpet-smoke":
            negatives.append(vector)
            continue
        index = ids.get(label) if source == "wikidata" else label_index(source, label, lookup)
        if index is None:
            rejected.add((source, label))
            if source.startswith("oxford"):
                raise ValueError(f"Oxford class was not matched: {label}")
            continue
        perceptual = int(signature, 16)
        if digest in seen or any((perceptual ^ known).bit_count() <= 2 for known in signatures[index]):
            continue
        seen.add(digest)
        signatures[index].append(perceptual)
        groups[source, index].append((digest, vector))

    splits = defaultdict(list)
    for (source, index), items in sorted(groups.items()):
        items.sort(key=lambda item: item[0])
        random.Random(f"petstore-split:{source}:{breeds[index]['id']}").shuffle(items)
        rows = [(source, index, vector, digest) if include_digest else (source, index, vector)
                for digest, vector in items]
        if source == "oxford-test":
            splits["test"].extend(rows)
        elif source == "wikidata" and len(rows) >= 3:
            splits["test"].append(rows[0])
            splits["train"].extend(rows[1:])
        elif len(rows) < 7:
            splits["train"].extend(rows)
        else:
            val_count = max(2, len(rows) // 6)
            test_count = 0 if source == "oxford-train" else max(2, len(rows) // 5)
            splits["validation"].extend(rows[:val_count])
            splits["test"].extend(rows[val_count:val_count + test_count])
            splits["train"].extend(rows[val_count + test_count:])
    return splits, negatives, sorted(rejected)


def encode_text(cache, prompts):
    tokenizer = Tokenizer.from_file(str(cache / "tokenizer.json"))
    tokenizer.enable_truncation(max_length=77)
    tokenizer.enable_padding(length=77, pad_id=49407, pad_token="<|endoftext|>")
    encoder = session(cache / "text_model_quantized.onnx", 4)
    inputs = {value.name for value in encoder.get_inputs()}
    embeddings = []
    for start in range(0, len(prompts), 32):
        tokens = tokenizer.encode_batch(prompts[start:start + 32])
        model_inputs = {
            "input_ids": np.asarray([token.ids for token in tokens], dtype=np.int64),
            "attention_mask": np.asarray([token.attention_mask for token in tokens], dtype=np.int64),
        }
        if not inputs <= model_inputs.keys():
            raise ValueError(f"Unexpected text encoder inputs: {inputs}")
        embeddings.append(encoder.run(["text_embeds"], {name: model_inputs[name] for name in inputs})[0])
    return normalize(np.concatenate(embeddings).astype(np.float32))


def text_profiles(cache, breeds):
    groups = COARSE_PROMPTS + [
        [
            f"a photo of a {breed['name']} {breed['species']}",
            f"a full body photo of the {breed['species']} breed {breed['name']}",
            f"a close-up photo of a {breed['name']}",
        ]
        for breed in breeds
    ]
    raw = encode_text(cache, [prompt for group in groups for prompt in group])
    result, cursor = [], 0
    for group in groups:
        result.append(normalize(raw[cursor:cursor + len(group)].mean(axis=0)))
        cursor += len(group)
    return np.stack(result[:len(COARSE_PROMPTS)]), np.stack(result[len(COARSE_PROMPTS):])


def learned_profiles(rows, species, text, regularization):
    count = len(species)
    vectors = np.stack([vector for _, _, vector in rows])
    indices = np.asarray([index for _, index, _ in rows])
    sizes = np.bincount(indices, minlength=count)
    profiles = np.zeros((count, text.shape[1]), dtype=np.float32)
    text_offsets = np.zeros(count, dtype=np.float32)
    reference_bias = np.zeros(count, dtype=np.float32)
    for index in np.flatnonzero((sizes > 0) & (sizes < 4)):
        profiles[index] = normalize(vectors[indices == index].mean(axis=0))
    for kind in (0, 1):
        classes = np.flatnonzero((species == kind) & (sizes >= 4))
        match = np.isin(indices, classes)
        x = vectors[match]
        y = (indices[match, None] == classes[None, :]).astype(np.float32)
        weights = (1 / np.sqrt(sizes[indices[match]])).astype(np.float32)
        weights /= weights.mean()
        x_mean = np.average(x, axis=0, weights=weights)
        y_mean = np.average(y, axis=0, weights=weights)
        x = x - x_mean
        y = y - y_mean
        covariance = (x.T * weights) @ x
        covariance.flat[::covariance.shape[0] + 1] += regularization
        fit = np.linalg.solve(covariance, (x.T * weights) @ y)
        profiles[classes] = fit.T
        reference_bias[classes] = y_mean - x_mean @ fit
        text_offsets[species == kind] = text[species == kind] @ x_mean
    return profiles, text_offsets, reference_bias, sizes


def scoring_inputs(rows, species, coarse, text, learned, text_offsets, reference_bias):
    vectors = np.stack([vector for _, _, vector in rows])
    truth = np.asarray([index for _, index, _ in rows])
    coarse_scores = vectors @ coarse.T
    assigned_species = np.argmax(coarse_scores[:, :2], axis=1)
    pet_score = coarse_scores[:, :2].max(axis=1) - coarse_scores[:, 2:].max(axis=1)
    text_scores = vectors @ text.T - text_offsets
    text_scores[assigned_species[:, None] != species[None, :]] = -np.inf
    return truth, pet_score, text_scores, vectors @ learned.T + reference_bias


def ranks(scores, text):
    ordered = np.argsort(-scores, axis=1, kind="stable")[:, :5]
    text_best = text.argmax(axis=1)
    for row in np.flatnonzero(~(ordered[:, :3] == text_best[:, None]).any(axis=1)):
        best = text_best[row]
        remaining = [index for index in ordered[row, 2:] if index != best]
        ordered[row, 2:] = [best, *remaining[:2]]
    return ordered


def metrics(ranking, truth, accepted):
    return {
        "photos": int(len(truth)),
        "breeds": int(np.unique(truth).size),
        "top1_accuracy": float(np.mean(accepted & (ranking[:, 0] == truth))),
        "top3_accuracy": float(np.mean(accepted & (ranking[:, :3] == truth[:, None]).any(axis=1))),
        "top5_accuracy": float(np.mean(accepted & (ranking == truth[:, None]).any(axis=1))),
        "rejected": int((~accepted).sum()),
    }


def combined_scores(text, visual, sizes, weight, floor):
    trained = weight * np.maximum(0, visual - floor) * (sizes >= 4)
    sparse = .16 * np.maximum(0, visual - .67) * ((sizes > 0) & (sizes < 4))
    return text + trained + sparse


def calibrate(inputs, sizes):
    truth, pet_score, text, visual = inputs
    # Keep the reject threshold below almost all labeled dog and cat validation photos.
    pet_margin = min(0.0, float(np.quantile(pet_score, .01)))
    accepted = pet_score >= pet_margin
    best = (-1, 0.0, 0.0)
    indices = np.arange(len(truth))
    for floor in (.04, .08, .12):
        for weight in (.24, .38, .52, .68, .85):
            scores = combined_scores(text, visual, sizes, weight, floor)
            report = metrics(ranks(scores, text), truth, accepted)
            masked = scores.copy()
            masked[indices, truth] = text[indices, truth]
            proxy = metrics(ranks(masked, text), truth, accepted)
            value = (report["top3_accuracy"] + .40 * report["top1_accuracy"]
                     + .30 * proxy["top3_accuracy"] + .25 * report["top5_accuracy"])
            if value > best[0]:
                best = (value, weight, floor)
    _, weight, floor = best
    scores = combined_scores(text, visual, sizes, weight, floor)
    ordered = ranks(scores, text)
    margin = scores[indices, ordered[:, 0]] - scores[indices, ordered[:, 1]]
    confidence = .12
    for cut in (.02, .03, .04, .055, .07, .09, .12):
        high = accepted & (sizes[ordered[:, 0]] >= 4) & (margin >= cut)
        if high.sum() >= 15 and np.mean(ordered[high, 0] == truth[high]) >= .88:
            confidence = cut
            break
    return best[0], weight, floor, confidence, pet_margin


def file_hash(path):
    with path.open("rb") as file:
        return hashlib.file_digest(file, "sha256").hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=Path, required=True)
    parser.add_argument("--catalog", type=Path, required=True)
    parser.add_argument("--assets", type=Path, required=True)
    parser.add_argument("--metrics", type=Path, required=True)
    parser.add_argument("features", type=Path, nargs="+")
    args = parser.parse_args()
    catalog = json.loads(args.catalog.read_text(encoding="utf-8"))
    breeds = catalog["breeds"]
    if len({breed["id"] for breed in breeds}) != len(breeds):
        raise ValueError("Duplicate breed IDs")
    splits, negatives, unmatched = split_features(args.features, breeds)
    print("Training profile counts", {split: len(rows) for split, rows in splits.items()}, flush=True)
    print("Building text vectors for", len(breeds), "breed entries", flush=True)
    coarse, text = text_profiles(args.cache, breeds)
    species = np.asarray([0 if breed["species"] == "dog" else 1 for breed in breeds])
    fits = []
    for regularization in (.05, .20, .60):
        profile = learned_profiles(splits["train"], species, text, regularization)
        learned, text_offsets, reference_bias, sizes = profile
        validation = scoring_inputs(splits["validation"], species, coarse, text, learned,
                                    text_offsets, reference_bias)
        fit = calibrate(validation, sizes)
        fits.append((fit, profile, regularization))
    fit, (learned, text_offsets, reference_bias, sizes), regularization = max(fits, key=lambda item: item[0][0])
    _, weight, floor, confidence, pet_margin = fit
    for breed, size in zip(breeds, sizes):
        breed["reference_photos"] = int(size)
    truth, pet_scores, text_scores, visual_scores = scoring_inputs(splits["test"], species, coarse, text, learned,
                                                                    text_offsets, reference_bias)
    accepted = pet_scores >= pet_margin
    scores = combined_scores(text_scores, visual_scores, sizes, weight, floor)
    ranking = ranks(scores, text_scores)
    test_sources = np.asarray([source for source, _, _ in splits["test"]])
    evaluation = {"overall": metrics(ranking, truth, accepted)}
    for source in sorted(set(test_sources)):
        group = test_sources == source
        evaluation[source] = metrics(ranking[group], truth[group], accepted[group])
    without_reference = scores.copy()
    indices = np.arange(len(truth))
    without_reference[indices, truth] = text_scores[indices, truth]
    evaluation["simulated_no_reference"] = metrics(ranks(without_reference, text_scores), truth, accepted)
    if negatives:
        other = np.stack(negatives) @ coarse.T
        evaluation["nonpet_smoke"] = {"photos": len(negatives),
                                      "rejected": int(((other[:, :2].max(axis=1) - other[:, 2:].max(axis=1))
                                                       < pet_margin).sum())}

    if not np.isfinite(text).all() or text.shape != (len(breeds), 512):
        raise ValueError("The full registry must have one valid profile per breed")
    model = args.cache / "vision_model_quantized.onnx"
    catalog["model"] = {
        "encoder": ENCODER_REVISION, "image_size": SIZE, "dimension": 512, "coarse_rows": len(coarse),
        "reference_weight": weight, "reference_floor": floor,
        "sparse_weight": .16, "sparse_floor": .67, "ridge_regularization": regularization,
        "confident_margin": confidence, "pet_margin": pet_margin, "encoder_sha256": file_hash(model),
    }
    args.assets.mkdir(parents=True, exist_ok=True)
    profiles = args.assets / "breed_profiles.bin"
    with profiles.open("wb") as file:
        np.concatenate((coarse, text, learned)).astype("<f4").tofile(file)
        np.stack((text_offsets, reference_bias)).astype("<f4").tofile(file)
    (args.assets / "breed_catalog.json").write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n",
                                                    encoding="utf-8")
    shutil.copyfile(model, args.assets / "breed_vision.onnx")
    shutil.copyfile(args.cache / "CLIP-LICENSE.txt", args.assets / "CLIP-LICENSE.txt")
    report = {
        "catalog": dict(Counter(breed["species"] for breed in breeds)),
        "with_reference": dict(Counter(breed["species"] for breed in breeds if breed["reference_photos"])),
        "trained_breeds": dict(Counter(breed["species"] for breed in breeds if breed["reference_photos"] >= 4)),
        "splits": {split: len(rows) for split, rows in splits.items()},
        "encoder_sha256": catalog["model"]["encoder_sha256"],
        "profiles_sha256": file_hash(profiles),
        "test": evaluation, "unmatched_source_labels": unmatched,
    }
    args.metrics.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({key: value for key, value in report.items() if key != "unmatched_source_labels"},
                     ensure_ascii=False, indent=2), flush=True)


if __name__ == "__main__":
    main()
