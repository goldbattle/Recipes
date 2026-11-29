"""Turns a Recipes backup .zip into demo data for screenshots, with made-up cooking history.

usage: python tools/demo_data.py "Recipes Backup.zip" out_dir [featured recipe name]

Writes out_dir/recipes/<uid>/ (the app's own storage layout). The featured recipe (default: the first
one with a photo) gets a cooking entry an hour ago with a photo, an automatic one 40 days ago and a
Christmas dinner; four more get a recent entry so "Recently Cooked" has an order. Load it with
tools/load_demo.sh.
"""
import datetime, json, os, shutil, sys, time, zipfile

src, out = sys.argv[1], sys.argv[2]
featured = sys.argv[3] if len(sys.argv) > 3 else None
DAY = 86_400_000
now = int(time.time() * 1000)

z = zipfile.ZipFile(src)
folders = {}
for n in z.namelist():
    f, _, name = n.partition("/")
    if name: folders.setdefault(f, []).append(name)

recipes = []
for f, names in sorted(folders.items()):
    if "recipe.json" not in names: continue
    j = json.loads(z.read(f + "/recipe.json"))
    d = os.path.join(out, "recipes", j["uid"])
    os.makedirs(d, exist_ok=True)
    for n in names:
        if n != "recipe.json": open(os.path.join(d, n), "wb").write(z.read(f + "/" + n))
    recipes.append((j, d))

with_photo = [r for r in recipes if r[0].get("photo")]
star = next((r for r in recipes if r[0]["name"] == featured), with_photo[0] if with_photo else recipes[0])
others = [r for r in with_photo if r is not star][:4]

j, d = star
photos = []
if j.get("photo"):
    shutil.copy(os.path.join(d, j["photo"]), os.path.join(d, "cooked-1.jpg"))
    photos = ["cooked-1.jpg"]
xmas = int(datetime.datetime(datetime.date.today().year - 1, 12, 25, 18).timestamp() * 1000)
j["cook_history"] = [
    {"time": now - 3_600_000, "auto": False, "note": "Doubled the sauce, everyone wanted seconds", "photos": photos},
    {"time": now - 40 * DAY, "auto": True, "note": "", "photos": []},
    {"time": xmas, "auto": False, "note": "Christmas dinner with the family", "photos": []},
]
for days, (o, _) in zip((1, 2, 6, 9), others):
    o["cook_history"] = [{"time": now - days * DAY, "auto": False, "note": "", "photos": []}]

for j, d in recipes:
    open(os.path.join(d, "recipe.json"), "w", encoding="utf-8").write(json.dumps(j))
print(f"{len(recipes)} recipes, featured: {star[0]['name']}")
