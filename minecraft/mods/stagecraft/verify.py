"""Verify run logs and compare both installed copies with the release artifact."""
from pathlib import Path
from hashlib import sha256
from sys import argv

single = Path(argv[1]).read_text()
folder = Path(argv[2])
client = (folder/"client.log").read_text()
server = (folder/"boot.log").read_text()
version = next(line.split("=",1)[1] for line in Path("gradle.properties").read_text().splitlines()
               if line.startswith("mod_version="))
jar = Path("build/libs")/f"stagecraft-{version}.jar"
digest = sha256(jar.read_bytes()).hexdigest()
for mods in (folder/"mods", Path("build/run/clientGameTest/mods")):
    assert sha256((mods/jar.name).read_bytes()).hexdigest() == digest, mods

for text in (single, server, client):
    assert "jar(mods/"+jar.name+")" in text, "not an installed-jar run"
for text in (single,client):
    assert "HHTEST RESULT PASS" in text and "HHTEST RESULT FAIL" not in text
    assert text.count("SC_TEST PASSWORD DENY + ACCEPT + SPRINT + SLAB + HAND + LID + RETURN") == 2
    assert text.count("SC_TEST BUTTON + LAMPS + LEVER + CHAIN + DIALOGUE") == 2
    assert "SC_TEST BOOKMARK AFTER REJOIN" in text
    assert text.index("SC_TEST BUTTON + LAMPS") < text.index("SC_TEST BOOKMARK AFTER REJOIN") < text.rindex("SC_TEST BUTTON + LAMPS")
    print(*[line for line in text.splitlines() if line.startswith("SC_TEST")],sep="\n")
for label in ("BRUSH + CHEST PROTECTION + UNDO + REDO", "STILL + ROAM", "FOLLOW", "GUARD",
              "HOSTILE SURVIVAL + CREATIVE + SPECTATOR", "PATROL TWO LAPS",
              "PREVIEW + OBSTRUCTION", "SAVE + REOPEN + REPLAY"):
    assert "SC_TEST "+label in single, label
assert "препятствие у" in single
assert single.count("Запись сохранена") >= 2
assert server.count("Старт • Проверка") >= 2
assert server.count("Старт • К сундуку") >= 6
assert server.count("Сцена завершена") >= 6
for issue in ("Сцена прервана", "Механизм изменён", "Действие пропущено", "Нет получателя сигнала"):
    assert issue not in server, issue
assert "Фигура сохранена" in single and "Загружена фигура" in single
assert "Предъявите пропуск" in client
assert "Made Tester no longer a server operator" in server
assert server.count("logged in with entity id")>=2
assert client.count("SC_TEST TEMPLATE + SIGNAL")==2
assert "SC_TEST DEDICATED CREATE + EDIT + TWO ACTORS + DEOP + RECONNECT" in client
after_deop = client.split("Made Tester no longer a server operator",1)[1]
assert "[Stagecraft]" not in after_deop
print("JAR SHA-256",digest)
