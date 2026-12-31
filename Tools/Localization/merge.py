#!/usr/bin/env python3
"""Injecte une traduction (Tools/Localization/<langue>.json) dans ChessArena/Localizable.xcstrings.

Usage : python3 Tools/Localization/merge.py en
À ne lancer que lorsque la langue est complète : dès qu'elle figure dans le catalogue,
iOS l'affiche aux appareils réglés sur cette langue. Voir TASKS.md, « Traduction ».
"""
import json, pathlib, re, sys

root = pathlib.Path(__file__).resolve().parents[2]
lang = sys.argv[1] if len(sys.argv) > 1 else sys.exit(__doc__)
catalog_path = root / "ChessArena" / "Localizable.xcstrings"
catalog = json.loads(catalog_path.read_text(encoding="utf-8"))
translations = json.loads((pathlib.Path(__file__).parent / f"{lang}.json").read_text(encoding="utf-8"))

spec = re.compile(r"%(?:\d+\$)?(?:[-+ 0#]*\d*(?:\.\d+)?)(lld|ld|d|@|f|%)")
missing, mismatched = [], []
for key, entry in catalog["strings"].items():
    if not key.strip():
        continue
    value = translations.get(key)
    if value is None:
        missing.append(key)
        continue
    # Le texte de référence est la clé elle-même, sauf pour les clés symboliques (push_*) qui portent un texte français.
    source = entry.get("localizations", {}).get(catalog["sourceLanguage"], {}).get("stringUnit", {}).get("value", key)
    if sorted(spec.findall(source)) != sorted(spec.findall(value)):
        mismatched.append(key)
        continue
    entry.setdefault("localizations", {})[lang] = {"stringUnit": {"state": "translated", "value": value}}

if missing or mismatched:
    print(f"{len(missing)} texte(s) sans traduction, {len(mismatched)} avec des paramètres différents : rien n'est écrit.")
    for key in (missing + mismatched)[:20]:
        print("  -", key)
    sys.exit(1)
catalog_path.write_text(json.dumps(catalog, ensure_ascii=False, indent=2, sort_keys=True) + "\n", encoding="utf-8")
print(f"{lang} : {len(translations)} traductions injectées. Ajouter « {lang} » à knownRegions dans le projet Xcode.")
