# Arbeitsregeln NagaClassic

## Ziel
Voll spielbarer MapleStory-Classic-Server (Content ~v40), Struktur wie MoopleDEV/MoopleEurope.
Spielwerte aus Classic-WZ, Pakete/Opcodes aus dem 18.11.-Client (Localhost_v2.0.0.exe, opcodes=client-20261118).

## Harte Regeln
1. Keine Fallbacks, Workarounds, Schalter oder Platzhalterwerte. Fehlen Daten oder ist ein Paket unklar: stoppen und fragen, nicht raten.
2. Jeder Opcode und jedes Paketformat braucht einen Beleg (Client-Disassembly-Adresse oder Capture). Ohne Beleg wird nichts eingebaut.
3. Jeder Spielwert kommt aus der WZ. Fehlt er dort, die Quelle nennen (z. B. MeowDB) und markieren.
4. Kein Code nur für Tests. Was geschrieben wird, muss vom Spiel aufgerufen werden, sonst raus.
5. Keine v83-Systeme oder -Sonderfälle nur, weil die Referenz sie hat. Kein Umbau nur für ähnlichere Namen.
6. Keine neuen Klassen, die MoopleDEV-Zuständigkeiten bündeln (kein neues ClassicGameSession). Logik gehört in die passende Fachklasse.
7. DB: nur nagaclassic_mscw.sql und monsterdrop.sql. Keine Migrationsdateien, keine Spalten ohne Nutzer im Code.
8. Keine .md-Dateien im Repo außer dieser, Kommentare nur wo nötig und nur englisch, keine persönlichen Daten, Lizenzhinweise (OdinMS, MoopleDEV) erhalten.
9. Login, Handshake, Heartbeat und Ping/Pong nie ohne ausdrücklichen Auftrag ändern.

## Ablauf pro Aufgabe
1. Erst lesen: Wie macht MoopleDEV das, was sagt die WZ, was erwartet der Client? Kurz zusammenfassen.
2. Kleine Schritte, ein Thema pro Commit, lokal committen, nie pushen.
3. ant clean jar test muss grün sein. Neue Logik bekommt einen Test, der den echten Spielpfad aufruft.
4. Server aus dist\ starten, keine build-*-Ordner liegen lassen.

## Bericht am Ende (Pflicht, ehrlich)
- Was im Spiel wirkt (mit Aufrufstelle Datei:Zeile)
- Was nur geschrieben, aber noch nicht eingebunden ist
- Was ungeprüft ist und was ich ingame testen muss
- Keine Erfolgsmeldung ohne echte Testausgabe
