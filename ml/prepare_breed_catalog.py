"""Assemble an auditable breed snapshot from kennel and cat registry lists."""

import argparse
from collections import Counter
import json
from pathlib import Path
import re
import unicodedata

from bs4 import BeautifulSoup


SOURCES = {
    "FCI": "https://www.fci.be/en/Nomenclature/",
    "AKC": "https://www.akc.org/public-education/resources/general-tips-information/dog-breeds-sorted-groups/",
    "UKC": "https://www.ukcdogs.com/breed-standards",
    "VKA": "https://vka.vn/tai-van-ban/",
    "TICA": "https://tica.org/ticas-breeds/browse-all-breeds/",
    "TICA rules": "https://tica.org/wp-content/uploads/2024/03/Standing-Rules-Version-A-12-Feb-2026.pdf",
    "CFA": "https://cfa.org/breeds/",
}

DOG_EQUIVALENTS = {
    "Akita": ["Japanese Akitainu", "Japanese Akita Inu"],
    "American Cocker Spaniel": ["Cocker Spaniel"],
    "Beauceron": ["Beauce Sheepdog", "Berger de Beauce"],
    "Bergamasco Sheepdog": ["Bergamasco Shepherd Dog", "Bergamasco"],
    "Berger Picard": ["Picardy Sheepdog"],
    "Black Russian Terrier": ["Russian Black Terrier"],
    "Bolognese": ["Bolognese Dog", "Bologenese"],
    "Borzoi": ["Borzoi - Russian Hunting Sighthound"],
    "Braque de Bourbonnais": ["Bourbonnais Pointing Dog"],
    "Braque Français Pyrénées": ["Braque Francais Pyrenean", "French Pointing Dog - Pyrenean Type"],
    "Brittany": ["Brittany Spaniel"],
    "Brussels Griffon": ["Griffon Bruxellois"],
    "Bulldog": ["English Bulldog", "British Bulldog"],
    "Cane Corso": ["Italian Corso Dog", "Cane Corso Italiano"],
    "Cavalier King Charles Spaniel": ["Cavalier King Charles"],
    "Cirneco dell'Etna": ["Cirneco of Etna"],
    "Central Asian Shepherd Dog": ["Central Asia Shepherd Dog"],
    "Cesky Terrier": ["Czech Terrier"],
    "Chinese Shar-Pei": ["Shar Pei"],
    "Croatian Sheepdog": ["Croatian Shepherd Dog"],
    "Czechoslovakian Wolfdog": ["Czechoslovakian Vlciak"],
    "Dachshund": ["Dachshunds", "Teckel"],
    "Doberman Pinscher": ["Dobermann", "Doberman"],
    "English Toy Spaniel": ["King Charles Spaniel"],
    "Entlebucher Mountain Dog": ["Entlebuch Cattle Dog"],
    "Finnish Lapphund": ["Finnish Lapponian Dog"],
    "Glen of Imaal Terrier": ["Irish Glen Of Imaal Terrier"],
    "German Shepherd Dog": ["German Shepherd", "Deutscher Schäferhund", "Alsatian"],
    "German Shorthaired Pointer": ["German Short-Haired Pointing Dog", "Deutsch Kurzhaar"],
    "German Wirehaired Pointer": ["German Wire-Haired Pointing Dog", "Deutsch Drahthaar"],
    "German Longhaired Pointer": ["German Long-Haired Pointing Dog", "Deutsch Langhaar"],
    "German Pinscher": ["Deutscher Pinscher"],
    "Great Dane": ["Deutsche Dogge"],
    "Great Pyrenees": ["Pyrenean Mountain Dog", "Chien de Montagne des Pyrénées"],
    "Greater Swiss Mountain Dog": ["Great Swiss Mountain Dog"],
    "Ibizan Hound": ["Podenco Ibicenco"],
    "Irish Setter": ["Irish Red Setter"],
    "Italian Greyhound": ["Italian Sighthound", "Piccolo Levriero Italiano"],
    "Jack Russell Terrier": ["Russell Terrier"],
    "Jagdterrier": ["German Hunting Terrier"],
    "Jindo": ["Korea Jindo Dog"],
    "Kai Ken": ["Kai"],
    "Karelian Bear Dog": ["Karelian Bearhound"],
    "Kromfohrlander": ["Kromfohrländer"],
    "Kishu Ken": ["Kishu"],
    "Lowchen": ["Little Lion Dog", "Petit Chien Lion", "Löwchen"],
    "Miniature American Shepherd": ["Mini American Shepherd"],
    "Mastiff": ["English Mastiff"],
    "Norwegian Elkhound": ["Norwegian Elkhound Grey"],
    "Norwegian Lundehund": ["Norwegian Lundhund"],
    "Papillon": ["Continental Toy Spaniel", "Epagneul Nain Continental", "Phalène"],
    "Pekingese": ["Pekinese", "Peking Palasthund"],
    "Peruvian Inca Orchid": ["Peruvian Hairless Dog"],
    "Plott Hound": ["Plott"],
    "Pointer": ["English Pointer"],
    "Polish Lowland Sheepdog": ["Polski Owczarek Nizinny"],
    "Portuguese Podengo Pequeno": ["Portuguese Podengo Small"],
    "Portuguese Podengo": ["Portuguese Warren Hound", "Portuguese Warren Hound - Portuguese Podengo"],
    "Portuguese Pointer": ["Portuguese Pointing Dog"],
    "Poodle": ["Poodle (Toy)", "Caniche"],
    "Pyrenean Shepherd": ["Long-Haired Pyrenean Sheepdog", "Berger des Pyrénées à poil long"],
    "Russian Toy": ["Russkiy Toy"],
    "Rafeiro de Alentejo": ["Rafeiro Of Alentejo"],
    "Saint Bernard": ["St. Bernard", "Saint Bernard Dog", "St. Bernhardshund"],
    "Scottish Deerhound": ["Deerhound"],
    "Shiba Inu": ["Shiba"],
    "Siberian Husky": ["Husky"],
    "Schapendoes": ["Dutch Schapendoes"],
    "Silky Terrier": ["Australian Silky Terrier"],
    "Slovakian Wirehaired Pointer": ["Wirehaired Slovakian Pointer"],
    "Small Münsterländer": ["Small Munsterlander", "Small Musterlander Pointer"],
    "Smooth Fox Terrier": ["Fox Terrier (Smooth)"],
    "Soft Coated Wheaten Terrier": ["Irish Soft Coated Wheaten Terrier", "Wheaten Terrier"],
    "Spanish Water Dog": ["Perro de Agua Español"],
    "Spinone Italiano": ["Italian Spinone"],
    "Stabyhoun": ["Stabijhoun"],
    "Standard Schnauzer": ["Schnauzer"],
    "Swedish Vallhund": ["Västgötaspets"],
    "Thai Bangkaew Dog": ["Thai Banghaew"],
    "Tibetan Terrier": ["Tibetan Terrier Tsang Apso"],
    "Transylvanian Hound": ["Hungarian Hound - Transylvanian Scent Hound", "Erdélyi Kopó"],
    "Vizsla": ["Hungarian Short-Haired Pointer (Vizsla)", "Hungarian Short-Haired Pointer"],
    "Volpino Italiano": ["Italian Volpino"],
    "Welsh Corgi Cardigan": ["Cardigan Welsh Corgi", "Welsh Corgi (Cardigan)"],
    "Welsh Corgi Pembroke": ["Pembroke Welsh Corgi", "Welsh Corgi (Pembroke)"],
    "Wire Fox Terrier": ["Fox Terrier (Wire)"],
    "Wirehaired Pointing Griffon": ["French Wire-Haired Korthals Pointing Griffon", "Griffon Korthals",
                                   "Wire-Haired Pointing Griffon Korthals"],
    "Wirehaired Vizsla": ["Hungarian Wire-Haired Pointer (Vizsla)", "Hungarian Wire-Haired Pointer"],
    "Xoloitzcuintli": ["Xoloitzcuintle", "Mexican Hairless Dog"],
}

CAT_EQUIVALENTS = {
    "Exotic Shorthair": ["Exotic"],
    "Havana Brown": ["Havana"],
    "Khao Manee": ["Khaomanee"],
    "Norwegian Forest Cat": ["Norwegian Forest"],
    "Oriental Shorthair": ["Oriental Short Hair"],
    "Oriental Longhair": ["Oriental Long Hair", "Javanese Cat"],
    "RagaMuffin": ["Ragamuffin"],
    "Tennessee Rex Longhair": ["Tennessee Rex LH"],
    "Tennessee Rex Shorthair": ["Tennessee Rex SH"],
}

VIETNAMESE = {
    "German Shepherd Dog": "Béc-giê Đức",
    "Belgian Malinois": "Béc-giê Bỉ Malinois",
    "Miniature Pinscher": "Phốc hươu",
    "Pomeranian": "Phốc sóc",
    "Siberian Husky": "Husky Siberia",
    "Alaskan Malamute": "Alaska Malamute",
    "Dachshund": "Lạp Xưởng",
    "Pekingese": "Bắc Kinh",
    "Welsh Corgi Cardigan": "Corgi Cardigan",
    "Welsh Corgi Pembroke": "Corgi Pembroke",
    "British Shorthair": "Anh lông ngắn",
    "British Longhair": "Anh lông dài",
    "Persian": "Ba Tư",
    "Russian Blue": "Nga xanh",
    "Siamese": "Xiêm",
    "Egyptian Mau": "Mau Ai Cập",
    "Scottish Fold": "tai cụp Scotland",
    "Scottish Fold Longhair": "tai cụp Scotland lông dài",
    "Norwegian Forest Cat": "rừng Na Uy",
    "Phu Quoc Ridgeback": "Xoáy Phú Quốc",
    "Hmong Bobtail": "H’Mông cộc đuôi",
    "Bac Ha Dog": "Bắc Hà",
}


def key(value):
    ascii_name = unicodedata.normalize("NFKD", value.casefold()).replace("đ", "d")
    ascii_name = "".join(ch for ch in ascii_name if not unicodedata.combining(ch))
    words = re.findall(r"[a-z0-9]+", ascii_name)
    return "".join(word for word in words if word not in ("dog", "cat"))


def soup(path):
    return BeautifulSoup(path.read_bytes(), "html.parser")


def name_and_aliases(name, species):
    variants = DOG_EQUIVALENTS if species == "dog" else CAT_EQUIVALENTS
    for standard, names in variants.items():
        if key(name) in {key(alias) for alias in (standard, *names)}:
            return standard, set([name, *names]) - {standard}
    return name, set()


class Catalog:
    def __init__(self):
        self.entries = {}
        self.names = {}

    def add(self, identity, species, raw_name, registry, other_names=(), independent=False):
        name, aliases = name_and_aliases(raw_name, species)
        aliases.update(other_names)
        alias_keys = [(species, key(alias)) for alias in sorted({name, *aliases})]
        previous = {self.names[alias] for alias in alias_keys if alias in self.names}
        if not independent and len(previous) == 1:
            identity = previous.pop()
        entry = self.entries.get(identity)
        if entry is None:
            translated = VIETNAMESE.get(name, name)
            prefix = "Chó " if species == "dog" else "Mèo "
            entry = {"id": identity, "species": species, "name": name, "label": prefix + translated,
                     "aliases": [], "registries": []}
            self.entries[identity] = entry
        entry["aliases"] = sorted((set(entry["aliases"]) | aliases | {name}) - {entry["name"]})
        if registry not in entry["registries"]:
            entry["registries"].append(registry)
        for alias in alias_keys:
            self.names.setdefault(alias, identity)


def fci(catalog, directory):
    count = set()
    for file in [directory / "fci.html", *(directory / f"fci{n}.html" for n in range(1, 11))]:
        for link in soup(file).find_all("a", href=True):
            match = re.fullmatch(r"/en/nomenclature/.+-(\d+)\.html", link["href"], flags=re.I)
            if not match:
                continue
            number = match[1]
            title = " ".join(link.get_text(" ", strip=True).split())
            sections = re.split(r"\s+\(" + number + r"\)\s*", title, maxsplit=1)
            if len(sections) != 2 or number in count:
                continue
            original = sections[0].title()
            english = sections[1].removeprefix("(").removesuffix(")").title() or original
            catalog.add("fci-" + number, "dog", english,
                        "FCI provisional" if file.stem == "fci" else "FCI",
                        [original], independent=True)
            count.add(number)
    if len(count) < 350:
        raise ValueError(f"Only extracted {len(count)} FCI breed standards")


def akc(catalog, directory):
    names = []
    for ordered in soup(directory / "akc.html").find_all("ol"):
        items = ordered.find_all("li", recursive=False)
        if len(items) < 12:
            continue
        for item in items:
            title = item.get_text(" ", strip=True).strip(" *")
            if 2 < len(title) <= 80 and "\n" not in title:
                names.append(title)
    if len(set(names)) < 200:
        raise ValueError("The AKC group lists were incomplete")
    for name in dict.fromkeys(names):
        if name == "Akita":
            name = "American Akita"
        if name == "Collie":
            for variety in ("Collie Rough", "Collie Smooth"):
                catalog.add("akc-" + key(variety), "dog", variety, "AKC")
        else:
            catalog.add("akc-" + key(name), "dog", name, "AKC")


def cats(catalog, directory):
    names = json.loads((directory / "tica.json").read_text(encoding="utf-8"))
    if len(names) < 73:
        raise ValueError("TICA snapshot was incomplete")
    for item in names:
        catalog.add("tica-" + item["id"].lower(), "cat", item["name"], "TICA")
    cfa_names = set()
    for file in sorted(directory.glob("cfa*.html")):
        for link in soup(file).find_all("a", href=True):
            match = re.search(r"/breed/([a-z0-9-]+)/?$", link["href"])
            if not match:
                continue
            heading = link.find(["h2", "h3", "h4", "h5"])
            name = heading.get_text(" ", strip=True) if heading else match[1].replace("-", " ").title()
            if name == "Oriental":
                for variety in ("Oriental Longhair", "Oriental Shorthair"):
                    catalog.add("cfa-" + key(variety), "cat", variety, "CFA")
            else:
                catalog.add("cfa-" + match[1], "cat", name, "CFA")
            cfa_names.add(match[1])
    if len(cfa_names) < 40:
        raise ValueError(f"Only extracted {len(cfa_names)} CFA breeds")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pages", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    catalog = Catalog()
    fci(catalog, args.pages)
    akc(catalog, args.pages)
    for name, aliases in {
        "American Pit Bull Terrier": ["APBT", "Pitbull"],
        "American Bully": [],
    }.items():
        catalog.add("ukc-" + key(name), "dog", name, "UKC", aliases)
    for name, aliases in {
        "Phu Quoc Ridgeback": ["Phú Quốc", "Xoáy Phú Quốc", "Vietnamese Ridgeback"],
        "Hmong Bobtail": ["H’Mông cộc đuôi", "Hmong Docked Tail Dog"],
        "Bac Ha Dog": ["Bắc Hà", "Bac Ha"],
    }.items():
        catalog.add("vka-" + key(name), "dog", name, "VKA", aliases)
    for name in ("Bakharwal Dog", "Chippiparai", "Kombai", "Mudhol Hound", "Indian Pariah Dog",
                 "Rajapalayam", "Indian Spitz"):
        catalog.add("dog-api-" + key(name), "dog", name, "Dog API")
    cats(catalog, args.pages)
    entries = sorted(catalog.entries.values(), key=lambda item: (item["species"], key(item["name"]), item["id"]))
    for entry in entries:
        entry["aliases"] = [alias for alias in entry["aliases"] if alias.casefold() != entry["name"].casefold()]
    if any(len(item["label"]) > 100 for item in entries):
        raise ValueError("A breed display label is too long for a PetStore care record")
    args.out.write_text(json.dumps({"sources": SOURCES, "breeds": entries}, ensure_ascii=False, indent=2) + "\n",
                        encoding="utf-8")
    print("Species:", dict(Counter(item["species"] for item in entries)))
    print("Registries:", dict(Counter(source for item in entries for source in item["registries"])))


if __name__ == "__main__":
    main()
