# MSCW test list

Stand: 2026-11-22 (abends), Abschnitt J vom 2026-12-03. Offene Client-Tests fÃ¼r NagaClassic (MapleStory Classic World), gegliedert wie
MoopleEuropes `EMS70_TEST_LIST.md`. Ein Schritt gilt erst als erledigt, wenn er im Windows-Client
bestÃ¤tigt ist; automatische Tests und Emulationsnachweise ersetzen den Spieltest nicht.

**So meldest du:** Schritt ausfÃ¼hren, dann die Schrittnummern schreiben und â€žLog ist daâ€œ. Die Spalte
*Log* sagt, welche Pakete ich suche. Ein `?` beim Opcode heiÃŸt: nur aus dem Client-Code gelesen bzw. noch
unbekannt, der Mitschnitt bestÃ¤tigt ihn.

Legende: **C2S** = Client an Server, **S2C** = Server an Client. Status: **offen** (noch nie im Client
getestet), **Mitschnitt nÃ¶tig** (Paket unbekannt, ich brauche deinen Mitschnitt), **behoben â€“ erneut testen**.

---

## Schnellstart

1. **Neu starten:** Server beenden, `build_server.bat`, dann Login- und Channel-Server starten (ich habe
   den Debug-Server mit dem aktuellen Stand bereits neu gestartet; Ports 8484/8485).
2. **Log:** Mit `PACKET_CAPTURE = true` in `src/constants/DebuggOptions.java` (anschließend neu bauen und neu starten) schreibt der Channel-Server pro Verbindung eine Datei nach
   `channel-packets/` (`*.rx.bin` = C2S, `*.tx.bin` = S2C, `*.txt` = Ablauf). Im Server-Log stehen die
   Sendemarken wie `local_quest_started`, `local_crafting_completed`, `local_quest_record_ex`.
3. **Test-Items ohne IDs tippen:** `/m 900000000` (The Manager's Room) â†’ **Maple Administrator** (NPC
   900001) â†’ *Get test items*. Sets: Crafting-Materialien und Katalysatoren, TrÃ¤nke/Buff-TrÃ¤nke/Kits,
   AusrÃ¼stung jeder Kategorie. Derselbe NPC gibt 1.000.000 Meso, setzt Level, Job und die Crafting-Stufe
   aller sechs Berufe und warpt zu den Testkarten (Perion, Henesys-Rathaus, Henesys). Nur fÃ¼r GM.
4. **Karten suchen:** `/m hene` listet alle Karten mit â€žheneâ€œ im Namen im Chat, aufsteigend nach Map-ID
   (hÃ¶chstens 30, dann â€žn more, refine the searchâ€œ). `/m <Map-ID>` warpt wie bisher.
5. **Absturz:** Uhrzeit und letzte Aktion notieren; die Mitschnitt-Datei der Sitzung bitte aufheben.

## A. Login, Handshake, Ping (kritisch)

| # | Test | Items / wo | Erwartet | Log | Status |
|---|------|------------|----------|-----|--------|
| A1 | Login und Weltauswahl | Login-Server 8484 | Login, Weltliste, Charakterliste ohne Trennung | C2S 0x74, 0x76; S2C 0x00, 0x0B, 0x0F | offen |
| A2 | Charakter betreten | Channel 8485 | Karte lÃ¤dt, Inventar, Meso, Skills und Berufe stimmen | C2S 0x7D; S2C 0x1A9 (CharacterData) | offen |
| A3 | Ping/Pong 10 min idle | beliebige Karte mit Monstern | kein `Connection reset`; bekannter Absturz bei Mob-Steuerung siehe KNOWN_ISSUES | S2C 0x1A, C2S 0x9B, 0x2FE | offen |
| A5 | Weltschild | Login | genau ein Schild â€žWindiaâ€œ (Client-ID 80), Kanalwahl und Charakterauswahl wie vorher | S2C 0x0B (Welt-ID 80) | bestÃ¤tigt 22.11. |
| A4 | Kanalwechsel und Logout | MenÃ¼ | Wechsel und RÃ¼ckkehr zum Login | C2S 0xD4, 0x1C0; S2C 0x10, 0x108 | offen |
| A6 | Logout zur Weltauswahl (18.11) | Spiel â†’ MenÃ¼ â†’ Logoff | nach dem Logoff erscheint ohne Passwort die Weltauswahl (kein schwarzer Bildschirm), Kanal und Charakter wÃ¤hlbar; Log: `login_transition_issued`, dann `login_transition_consumed` | C2S 0x1BE, 0x80 (SERVERLIST_REREQUEST); S2C 0x107, 0x0B | offen |

## B. Quests

| # | Test | Items / wo | Erwartet | Log | Status |
|---|------|------------|----------|-----|--------|
| B1 | Job-Quests nur mit passendem Job | GM-Charakter, `/job 800`, dann `/job 200` ab Level 30, Magician-Ausbilder (NPC 313) | mit 800 weder GlÃ¼hbirne noch Questtext, der Klick zeigt den normalen NPC-Text; mit 200 GlÃ¼hbirne, Quest 20100 wird im Client-Dialog angenommen | C2S 0x153 | behoben â€“ erneut testen |
| B2 | Roger annehmen/abgeben | Roger (Maple Island) | Quest direkt ohne â€žTalk to Roger Yes/Noâ€œ | C2S 0x153, S2C 0x8B | behoben â€“ erneut testen |
| B3 | Quest-EXP und Belohnungen | beliebige Quest mit EXP/Meso/Items | EXP-, Meso- und Item-Meldung | S2C 0x7E, 0x8B | behoben â€“ erneut testen |
| B4 | Sera â€žBorrowing a mirrorâ€œ | Sera | Quest lÃ¤uft durch | C2S 0x153 | behoben â€“ erneut testen |
| B5 | Sentinel-Quest | Quest-Drops der Sentinels | Quest-Item droppt (Aufheben siehe D4) | S2C 0x471 | Mitschnitt nÃ¶tig |
| B6 | Quest ablehnen | Quest 1002 / 1005 | gestartete Quest wird entfernt | C2S 0x153 Aktion 3 | offen |
| B7 | Quests mit `order` | z. B. 10006â€“10010 | Annehmen/Abgeben klappt (bisher still verweigert) | C2S 0x153 | behoben â€“ erneut testen |
| B8 | Quest-Dialog wie im Original | z. B. Sera (1000), Roger, eine neue Quest | Say.img-Zeilen mit Weiter/ZurÃ¼ck, letzte Zeile mit den Client-KnÃ¶pfen â€žAnnehmen/Ablehnenâ€œ (kein â€žAccept this quest? Yes/Noâ€œ), danach yes-/no-Text | S2C 0x55C Typ 0x11, C2S 0xF5 | offen |
| B9 | 2. Jobwechsel Magician | 20100 â†’ 20101 â†’ 20102 â†’ 20103 (NPC 313, 319), entsprechend 20003, 20203, 20303 | nach jedem Abschluss Ã¶ffnet der Client den nÃ¤chsten Quest, wenn er beim selben NPC beginnt; 20103 gibt 4031020, beim Abgeben folgt die Jobwahl | C2S 0x153, S2C 0x2DC | behoben â€“ erneut testen |
| B10 | Ruhm als Belohnung | eine Quest mit Ruhm, z. B. 10006 | Meldung â€žYou have gained fameâ€œ, Wert im Statusfenster, nach dem Einloggen unverÃ¤ndert | S2C 0x7E, STAT_CHANGED | offen |
| B11 | Belohnung wÃ¤hlen, AusrÃ¼stung | z. B. 10404 (Auswahl), 1008 (AusrÃ¼stung) | genau das gewÃ¤hlte Item kommt; bei vollem Inventar meldet der Client das und der Quest bleibt offen | C2S 0x153 Aktion 2, S2C 0x2DC | offen |
| B12 | Verlorenes Quest-Item | 20103 annehmen, 4031020 wegwerfen, NPC 319 anklicken | das Item kommt wieder | C2S 0x153 Aktion 0 | offen |

## C. Crafting und Wochenquests

| # | Test | Items / wo | Erwartet | Log | Status |
|---|------|------------|----------|-----|--------|
| C1 | Lehrling-Quest | Silas Irons, Perion 10004000, Quest 80008, ab Lv 10 | Beruf Schmieden gelernt, Handwerks-Tagebuch erscheint | S2C 0x83 (Skill 92000000) | offen |
| C2 | Barren herstellen | Werkbank (NPC 800010) in Perion, 5Ã— 4010000 + 100 Meso â†’ 4010100 | Balken lÃ¤uft, Erz/Meso weg, Barren da, Handwerks-EXP steigt. Am 22.11. im Client bestÃ¤tigt (Rezept 51000); Start-Request mitgeschnitten: Modus 0, u32 Tab, u32 Rezept, u8 Katalysator, u32 Anzahl | C2S 0x2F1 Modus 0/3; S2C 0x39B Typ 4/7 | bestÃ¤tigt |
| C3 | Mehrfach herstellen | wie C2, Anzahl 3 | drei DurchlÃ¤ufe nacheinander | C2S 0x2F1, S2C 0x39B Typ 7 | offen |
| C4 | Herstellen abbrechen | wÃ¤hrend des Balkens | Fenster setzt zurÃ¼ck, nichts verbraucht | C2S 0x2F1 Modus 1, S2C 0x39B Typ 5 | offen |
| C5 | Stufengrenze | Admin-NPC: Crafting-Stufe 2, Charakter Lv 10 | EXP-Balken bleibt voll, keine Stufe 3 vor Lv 15 | S2C 0x83 | offen |
| C6 | Katalysator | Test-Items Set 1 (4130000â€“4130003) | wird verbraucht, Ergebnis normal (Effekt offen, KNOWN_ISSUES) | S2C 0x72 | offen |
| C7 | Wochenquest | Silas Irons, Quest 80010 (Schmieden â‰¥ 2) | wird angeboten; nach Annehmen keine Wochenquest bei den anderen 5 Meistern | S2C 0x8B Subtyp 13 (Record 90007, ?) | offen |
| C8 | Wochenquest abgeben | 25Ã— Mob 14, 1Ã— 4010102 | 669 EXP, 497 Meso, 2002007, +20 Handwerks-EXP; bis Montag 00:00 UTC weg | S2C 0x8B, 0x83 | offen |
| C9 | Rezepte fÃ¼r AusrÃ¼stung | z. B. Lederarbeiter: Handschuhe | Ergebnis-AusrÃ¼stung mit richtigen Werten | S2C 0x72 | offen |

## D. Drops, Meso, Aufheben

| # | Test | Items / wo | Erwartet | Log | Status |
|---|------|------------|----------|-----|--------|
| D1 | Item-Drops | Monster nahe Henesys (`/m hene`) | Drops erscheinen und verschwinden nach Zeit | S2C 0x471, 0x472 | offen |
| D2 | Meso-Drops | beliebige Monster | Meso-Beutel erscheint | S2C 0x471 | offen |
| D3 | AusrÃ¼stungs-Drops | Monster mit AusrÃ¼stung in der Droptabelle | AusrÃ¼stung jeder Kategorie | S2C 0x471 | offen |
| D4 | Aufheben | Drop anklicken / Taste | Item/Meso im Inventar | C2S ? (unbekannt) | Mitschnitt nÃ¶tig |

## E. AusrÃ¼stung

| # | Test | Items / wo | Erwartet | Log | Status |
|---|------|------------|----------|-----|--------|
| E1 | Werte im Tooltip | Test-Items Set 3: 1002000, 1032000, 1050000, 1082000, 1092000, 1102000 | alle Werte inkl. MaxHP/MaxMP/Angriff/Magie. Die â€ž1â€œ am Icon ist normales Classic-Verhalten. Getragene Teile sind noch rot hinterlegt (offen) | S2C 0x1A9 bzw. 0x72 | behoben â€“ erneut testen |
| E2 | Anziehen jeder Kategorie | Set 3 | jede Kategorie an ihrem Platz (Ohrring 4, Handschuh 8, Umhang 9, Schild 10) | C2S 0x109 | offen |
| E3 | Ring in anderen Ring-Platz | Classic hat nur Cash-Ringe, daher noch nicht testbar | Ring an Platz 12/13/15/16 | C2S 0x109 | offen |
| E4 | `/create` | `/create 1082000` | Item im Inventar | C2S 0x18B | offen |

## F. TrÃ¤nke und Items

| # | Test | Items / wo | Erwartet | Log | Status |
|---|------|------------|----------|-----|--------|
| F1 | HP/MP-TrÃ¤nke | Set 2: 2000000â€“2000003 | HP/MP steigen, Trank weg | C2S 0x110; S2C 0x7E, 0x72 | behoben â€“ erneut testen |
| F2 | Buff-TrÃ¤nke | Set 2: 2002000â€“2002004, 2023000 | werden abgelehnt (Buff-Paket offen) â€“ bitte einen Mitschnitt vom Benutzen | S2C 0x7F ? | Mitschnitt nÃ¶tig |
| F3 | Kits | Set 2: 2002007â€“2002009 | noch ohne Wirkung (keine Daten), aber der Charakter bleibt nicht mehr hÃ¤ngen (vorher Softlock) | C2S 0x2F2 (u32 Slot, u32 Item), S2C 0x72 leer | behoben â€“ erneut testen |

## G. Pets, Cash-Shop, Beauty

| # | Test | Items / wo | Erwartet | Log | Status |
|---|------|------------|----------|-----|--------|
| G1 | Pet rufen | eigenes Pet | Pet erscheint | C2S 0x149, S2C 0x281 | offen |
| G2 | Cash-Shop betreten/verlassen | Admin-NPC: NX geben | Shop Ã¶ffnet, RÃ¼ckkehr ohne Absturz | C2S 0xD7; S2C 0x1AC, 0x1A9 | offen |
| G3 | Fashion-Kiste | Cash-Shop | Kiste Ã¶ffnet | C2S 0x118, S2C 0x1A3 | offen |
| G4 | Beauty-Album | Beauty-NPC | Speichern/Laden | C2S 0x2F7, S2C 0x1A5 | offen |

## H. NPCs und Befehle

| # | Test | Items / wo | Erwartet | Log | Status |
|---|------|------------|----------|-----|--------|
| H1 | Maple Administrator | 900000000, NPC 900001 | alle MenÃ¼punkte inkl. Test-Items, Meso, Crafting-Stufe, Warps | C2S 0xF4/0xF5, S2C 0x55E | offen |
| H2 | `/m <Text>` | `/m hene`, `/m perion`, `/m xyz` | gelbe Zeilen im eigenen Chat (keine Sprechblase), aufsteigend; â€žNo map name containsâ€œ ohne Treffer | S2C 0x8B Subtyp 12, Typ 7 | behoben â€“ erneut testen |
| H3 | `/m <ID>` | `/m 10004000` | Warp nach Perion | S2C 0x1A9 | offen |
| H4 | `/gmcommand` | Chat | Befehlsliste | S2C 0x55E | offen |

## I. Mehrspieler (0x022d)

| # | Test | Items / wo | Erwartet | Log | Status |
|---|------|------------|----------|-----|--------|
| I1 | Zweiter Spieler sichtbar | zwei Accounts, gleiche Karte | beide sehen sich, Bewegung, Chat | S2C 0x22D, 0x29D, 0x22F | offen (eigener Thread) |
| I2 | Party/Buddy | zwei Accounts | Einladen, Annehmen, Status | C2S 0x184, 0x195; S2C 0xA7, 0xA9 | offen |

## J. Nach dem Struktur-Umbau vom 03.12.2026

Alles hier lief schon vorher Ã¼ber den Server und soll sich genauso verhalten wie vor dem Umbau (Commits `bc82485`,
`725a7fd`, `6c36fc5`). Im Vergleich alt gegen neu war das so; offen ist der Test im Client.

| # | Test | Schritte | Erwartet | Status |
|---|------|----------|----------|--------|
| J1 | Einloggen | Charakter betreten | Karte, Inventar, Skills und Quests sind da | offen |
| J2 | Portal | durch ein normales Portal gehen und zurÃ¼ck | richtige Karte, richtiges Portal | offen |
| J3 | Kanalwechsel | Kanal wechseln und zurÃ¼ck | gleiche Karte, keine Trennung | offen |
| J4 | Cash Shop | betreten, etwas kaufen, ins Inventar legen, verlassen | NX sinken, zurÃ¼ck auf derselben Karte, aktive Buffs sind noch da | offen |
| J5 | NPC | NPC mit Quest, dann NPC ohne Quest anklicken | Quest im Client-Dialog bzw. ein Satz des NPCs, nie eine Questliste als Text; Fenster schlieÃŸt normal | offen |
| J6 | Quest | annehmen, aufgeben, wieder annehmen, abschlieÃŸen | Questlog stimmt, Belohnung kommt einmal | offen |
| J7 | AP und SP | 1 AP einzeln, AP automatisch, 1 SP verteilen | Werte steigen, Punkte sinken, Fenster reagiert weiter | offen |
| J8 | Items | Trank trinken, Stapel verschieben, Item wegwerfen und aufheben | Mengen stimmen, Inventar bleibt bedienbar | offen |
| J9 | Nahkampf, Fernkampf, Magie | je einen Angriff auf Monster | Schaden, EXP und Drops; MP und Munition sinken | offen |
| J10 | Buff | Buff zaubern, per Rechtsklick beenden | Symbol erscheint und verschwindet | offen |
| J11 | Schaden und Tod | von Monstern treffen lassen, bis 0 HP, wiederbeleben | RÃ¼ckkehrkarte mit 50 HP | offen |
| J12 | GM-Befehle im Chat | `/m hene`, `/m 10001000`, `/item 2000000 5`, `/gmcommand` | Kartenliste, Warp, 5 TrÃ¤nke, Befehlsliste | offen |
| J13 | GM-Befehle des Clients | `/levelset 50`, `/str 100`, `/create 1082000` | Level, STR und Item kommen an | offen |
| J14 | Maple Administrator | `/m 900000000`, NPC: Level, Test-Items, Meso | jeder MenÃ¼punkt wirkt | offen |
| J15 | `/gmoff` | eingeben, dann `/m hene` | Karte lÃ¤dt neu, der zweite Befehl bleibt ohne Wirkung; nach Neu-Einloggen wieder GM | offen |
| J16 | Crafting | etwas herstellen, einmal abbrechen | Material weg und Ergebnis da; beim Abbruch nichts verbraucht | offen |
| J17 | Pet | Pet rufen, Karte wechseln | Pet kommt mit | offen |
| J18 | Zwei Spieler | Chat, Freund einladen und orten, Party grÃ¼nden und verlassen, Handel Ã¶ffnen, chatten, abbrechen | beide sehen dasselbe, keine Trennung | offen |

`gainItem`, `haveItem` und `getPlayer` braucht noch kein Skript; sie sind gegen eine Testdatenbank geprÃ¼ft und werden mit dem
ersten Skript getestet, das sie benutzt.

## K. Lager und Taxis (04.12.2026)

Lager je Account, 4 PlÃ¤tze, 100 Mesos pro Einlagern, Herausnehmen kostenlos. Verwalter: 105 Lith Harbor (10000000), 220 Henesys
Park (10001050), 307 Ellinia (10002000), 405 Kerning City (10003000), 505 Perion (10004000), 604 Sleepywood (10005000),
704 Forgotten Hollow (10006000), 800009 Free Market Entrance (80002000). Beginner zahlen im Taxi 10 %.

| # | Test | Schritte | Erwartet | Log | Status |
|---|------|----------|----------|-----|--------|
| K1 | Lager Ã¶ffnen | `/m 10000000`, Mr. Kim anklicken, schlieÃŸen, wieder Ã¶ffnen | Lagerfenster mit 4 PlÃ¤tzen | S2C 0x573 | offen |
| K2 | Einlagern | TrÃ¤nke (Teilmenge), AusrÃ¼stung, Wurfsterne | Item wechselt ins Lager, je 100 Mesos weg | C2S 0xF8 Modus 5 | offen |
| K3 | Herausnehmen | Teilmenge und alles, AusrÃ¼stung | Item ist im Inventar, Werte unverÃ¤ndert, keine Kosten | Modus 4 | offen |
| K4 | Volles Lager | ein fÃ¼nftes Item einlagern | Meldung, Fenster reagiert weiter, keine Mesos weg | Ergebnis 0x11 | offen |
| K5 | Mesos | einzahlen, abheben | beide BetrÃ¤ge stimmen | Modus 7 | offen |
| K6 | Sortieren | Knopf im Fenster | Reihenfolge nach Item-ID | Modus 6 | offen |
| K7 | Account-Lager | anderer Charakter, anderer Ort | derselbe Inhalt | S2C 0x573 | offen |
| K8 | Regular Cab | NPC 200 Henesys, 301 Ellinia, 400 Kerning City, 500 Perion, 600 Sleepywood | Auswahl, Preis wird abgezogen, richtige Stadt | S2C 0x55C | offen |
| K9 | VIP Cab | NPC 104 Lith Harbor, 302 Ellinia | 10.000 Mesos, Ant Tunnel Park (10005070) | S2C 0x55C | offen |
| K10 | 2. Jobwechsel | Level 30, `/job 100` (200, 300, 400), GlÃ¼hbirne annehmen, Brief vom Lehrer zum Job Instructor bringen, PrÃ¼fung annehmen, im versteckten Gebiet 30 Dark Marbles sammeln (etwa 7 von 10 Monstern), beim Instructor drinnen hinaus, drauÃŸen abgeben, mit dem Beweis zum Lehrer | Auswahl der Berufe, danach neuer Beruf und SP | offen |
| K10 | Zu wenig Mesos, ablehnen | Taxi ohne Geld; bei der Frage No | Absage, keine Fahrt, nichts abgezogen | S2C 0x55C | offen |

## K. Fixes vom 04.12.2026 (nach dem Spieltest)

| # | Test | Schritte | Erwartet | Status |
|---|------|----------|----------|--------|
| K1 | Getragene AusrÃ¼stung | neu einloggen, Equip-Fenster Ã¶ffnen, ein Teil an- und ausziehen | kein getragenes Teil ist rot, die Werte zÃ¤hlen | behoben â€“ erneut testen |
| K2 | Cash Shop | betreten, kaufen, verlassen | kein Absturz | behoben â€“ erneut testen |
| K3 | Return Scroll | `/item 2030002 2`, `/item 2030000 2`, beide benutzen | Ellinia bzw. nÃ¤chste Stadt, Charakter bleibt bedienbar | behoben â€“ erneut testen |
| K4 | AusrÃ¼stung wegwerfen | neues Teil wegwerfen und aufheben, dann ein schon getragenes | das neue liegt am Boden, das getragene verschwindet (gebunden) | behoben â€“ erneut testen |
| K5 | Maple Leaf | Quest annehmen, Monster ab Level 10 tÃ¶ten: etwa jedes zehnte lÃ¤sst ein Maple Leaf fallen. 30 StÃ¼ck (schneller: `/item 4031151 30`) beim Maple Administrator in Henesys abgeben | Geschenk von Tag 1, am nÃ¤chsten Tag (00:00 UTC) wieder annehmbar | behoben â€“ erneut testen |
| K6 | Pumpkin-Event | Grandma Benson in Henesys anklicken, annehmen, Monster ab Level 10 tÃ¶ten (schneller: `/item 4031147 30`, `/item 4031148 30`, `/item 4031149 30`) | Pumpkin Piece, Pie Flour und Milk Jug fallen je etwa bei jedem zehnten Monster und lassen sich aufheben; danach anklicken und tauschen. Wer schon angenommen hatte: sie einmal anklicken | behoben â€“ erneut testen |
| K7 | Job-Quest Ã¼ber dem Kopf | Level 30, `/job 100` bzw. `/job 400`, GlÃ¼hbirne Ã¼ber dem Kopf | annehmen klappt von Ã¼berall | behoben â€“ erneut testen |
| K8 | `/admin` | auf einer beliebigen Karte | Maple Administrator Ã¶ffnet sich | offen |
| K9 | Crafting mit Processed Wood | das Rezept, das abgestÃ¼rzt ist | falls es wieder abstÃ¼rzt: Rezept und Uhrzeit; das Log nennt jetzt das Rezept | offen |
| K10 | Relog in der PrÃ¼fungskarte | 2. Jobwechsel: in die versteckte Karte gehen, ausloggen, wieder einloggen | Charakter steht drauÃŸen neben dem Job Instructor | behoben â€“ erneut testen |
| K11 | PrÃ¼fungskarte verlassen | drinnen den Job Instructor anklicken und rausgehen; einmal auch drinnen sterben | Charakter steht drauÃŸen neben dem Job Instructor | behoben â€“ erneut testen |
| K12 | Portal in den Baum | `/m 10002070`, unten in der Mitte am Baumeingang Pfeil hoch, innen wieder hinaus | rein in den Baum und am selben Eingang wieder heraus | behoben â€“ erneut testen |

## Mitschnitte, die ich brauche

1. **Aufheben eines Drops** (D4): Opcode und Aufbau sind unbekannt.
2. **Buff-Trank benutzen** (F2) und ggf. ein offizielles Buff-Paket.
3. **Stadtschreiber Arthur** (NPC 229, Henesys-Rathaus 10001007): Ablauf der BÃ¼rgerschaft.

---

## Automatische Tests (`ant test`)

`ant -Dbuild.dir=build-p4 -Ddist.dir=build-p4/dist clean jar test` vergleicht 175 FÃ¤lle mit
`test/golden/packets-client-20261118.golden` (Paketbytes bzw. protokollierte SQL-AblÃ¤ufe gegen die JDBC-Attrappe, WZ-
Fixtures unter `test/fixtures/wz`, nie `data/`).

| Kategorie | FÃ¤lle | Inhalt |
|-----------|-------|--------|
| Login, Welt, Charakterauswahl | 63 | login, world, characters, handshake, keepalive, redirect, codec, slea, writer, dispatch |
| Feld, Spieler, Monster | 17 | player, mob, model, drop |
| Items, Inventar, Meso | 39 | item, inventory, potion, meso, message (inkl. Chat-Zeilen), equipment, unlock (Entsperren abgelehnter Anfragen) |
| Quests und Wochenquests | 16 | quest (DB-AblÃ¤ufe), recurring |
| Crafting | 8 | crafting |
| Social | 11 | social (Party, Buddy) |
| Cash-Shop, Beauty, Pets | 8 | cash, album, pets |
| WZ, Skripte, GM | 13 | wz (Loader, Fixture-Baum), scripts, gm (Kartensuche) |

Nativ-Nachweise (Emulation des Original-Clients, nicht Teil von `ant test`; Dokumentation in
`analysis/items-drops-native-proof.md` und `docs/crafting-plan.md`): Drop-Pakete (Item, Meso,
AusrÃ¼stung), CharacterData-Masken (Meso, Inventarlisten, Quest-Record 16), AusrÃ¼stungs-Decoder mit allen
17 Werten, Crafting-Ergebnis 0x39B. Nur statisch gelesen: Crafting-Request 0x2F1, Quest-Record-Update
(0x8B Subtyp 13), KÃ¶rperteile der AusrÃ¼stung.
