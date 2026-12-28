#!/bin/zsh
# Met le catalogue de chaînes à jour d'après le code : à lancer après une compilation
# (xcodebuild … -derivedDataPath build). Xcode le fait de lui-même quand on compile depuis l'IDE.
cd "$(dirname "$0")/../.." || exit 1
find build/Build/Intermediates.noindex -name '*.stringsdata' -path '*ChessArena.build*' -print0 \
  | xargs -0 xcrun xcstringstool sync ChessArena/Localizable.xcstrings --stringsdata
python3 -c "import json; print(len(json.load(open('ChessArena/Localizable.xcstrings'))['strings']), 'textes dans le catalogue')"
