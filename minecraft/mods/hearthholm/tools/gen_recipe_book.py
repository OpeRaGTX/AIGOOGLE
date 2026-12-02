"""Wave T4: rebuilds only assets/hearthholm/recipe_book.json (the Chronicle's recipe list) from data/hearthholm/recipe,
using the same code as gen_assets.py, without rewriting any other asset."""
import json, os

HERE = os.path.dirname(os.path.abspath(__file__))
R = os.path.join(HERE, "..", "src", "main", "resources")
NS = "hearthholm"
src = open(os.path.join(HERE, "gen_assets.py"), encoding="utf-8").read()
ns = {"os": os, "json": json, "R": R, "NS": NS}
exec(src[src.index("def _norm_ing"):src.index('w(f"assets/{NS}/recipe_book.json", _book)')], ns)
with open(os.path.join(R, "assets", NS, "recipe_book.json"), "w", encoding="utf-8") as f:
    json.dump(ns["_book"], f, indent=2, ensure_ascii=False)
    f.write("\n")
print("recipe_book.json:", len(ns["_book"]), "recipes")
