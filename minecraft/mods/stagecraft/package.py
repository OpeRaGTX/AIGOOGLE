"""Package the playtested jar and a separate copy of the control world."""
import hashlib
import sys
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

root = Path(__file__).resolve().parent
dist = root.parents[1] / "dist"
dist.mkdir(exist_ok=True)
props = dict(line.split("=",1) for line in (root/"gradle.properties").read_text().splitlines()
             if "=" in line and not line.startswith("#"))
version = props["mod_version"]
jar = root/"build/libs"/f"stagecraft-{version}.jar"
test = root/"build/run/clientGameTest"
world = test/"saves"/sys.argv[1]
assert (world/"level.dat").is_file()
assert jar.read_bytes() == (test/"mods"/jar.name).read_bytes()
with ZipFile(jar) as z:
    assert z.testzip() is None and "META-INF/neoforge.mods.toml" in z.namelist()
    assert not any("harness" in name or "hearthholm" in name for name in z.namelist())
mod = dist / f"stagecraft-{version}-mc{props['minecraft_version']}-neoforge.zip"
with ZipFile(mod,"w",ZIP_DEFLATED) as z:
    z.write(jar,"mods/"+jar.name)
    z.write(root/"README.md","УСТАНОВКА.md")
    z.write(root/"TESTS.md","ПРОВЕРКИ.md")
    for name in ("0003_studio","0004_dialogue","0005_mechanisms","0006_chest","0007_after"):
        shot=test/"screenshots"/(name+".png")
        if shot.is_file():
            z.write(shot,"screenshots/"+shot.name)
control = dist / f"stagecraft-gates-{version}.zip"
with ZipFile(control,"w",ZIP_DEFLATED) as z:
    for file in sorted(world.rglob("*")):
        rel = file.relative_to(world)
        if file.is_file() and rel.parts[0] in ("level.dat","dimensions","data"):
            z.write(file,"Stagecraft Gates/"+rel.as_posix())
for archive in (mod,control):
    with ZipFile(archive) as z:
        assert z.testzip() is None
        assert sum(f.endswith(".jar") for f in z.namelist()) == int(archive == mod)
        print(archive.name,archive.stat().st_size)
print("JAR SHA-256",hashlib.sha256(jar.read_bytes()).hexdigest())
