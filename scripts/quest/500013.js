// Credits: NagasakiGG
// [Event] Thanksgiving Pumpkin Pie, second part (Quest.wz 500013): started by 500012 and active while the event runs. Its WZ
// data hides it at the NPC, so Grandma Benson's script (scripts/npc/900027.js) opens it. end() is the exchange; the recipes
// are from meowdb.com/msclassic/guides/thanksgiving-event-guide and maplestory-classic.com. Every furniture piece once: the
// received ones are the progress value of the completed 500012, so giving up 500013 does not reset them.
var FIRST = 500012;
var PUMPKIN = 4031147, FLOUR = 4031148, MILK = 4031149, WOOD = 4003001, CLOTH = 4003008, PARCHMENT = 4003009, SCREW = 4003000, BRANCH = 4000005;
var recipes = [
    { item: 2020027, parts: [[PUMPKIN, 3], [FLOUR, 3], [MILK, 3]] },
    { item: 3000086, once: true, parts: [[PUMPKIN, 30], [FLOUR, 30], [MILK, 30]] },
    { item: 3000088, once: true, parts: [[PUMPKIN, 50], [WOOD, 50], [CLOTH, 30], [SCREW, 50]] },
    { item: 3000089, once: true, parts: [[PUMPKIN, 100], [BRANCH, 80], [WOOD, 80], [PARCHMENT, 30]] },
    { item: 3000090, once: true, parts: [[PUMPKIN, 200], [WOOD, 100], [CLOTH, 80], [PARCHMENT, 50], [SCREW, 500]] }
];
var status = -1, chosen = null;

function received(item) { return ("," + qm.getQuestProgress(FIRST) + ",").indexOf("," + item + ",") >= 0; }

function end(mode, type, selection) {
    if (Number(mode) !== 1) { qm.dispose(); return; }
    status++;
    if (status === 0) {
        var menu = "What would you like for your ingredients?\r\n";
        for (var i = 0; i < recipes.length; i++) {
            if (recipes[i].once && received(recipes[i].item)) continue;
            menu += "\r\n#L" + i + "##i" + recipes[i].item + "# #b#t" + recipes[i].item + "##k";
            for (var k = 0; k < recipes[i].parts.length; k++) menu += (k ? ", " : ": ") + recipes[i].parts[k][1] + " #t" + recipes[i].parts[k][0] + "#";
            menu += "#l";
        }
        qm.sendSimple(menu);
    } else if (status === 1) {
        chosen = recipes[Number(selection)];
        if (chosen.once) trade(1);
        else qm.sendGetNumber("How many #b#t" + chosen.item + "##k?", 1, 1, 100);
    } else if (status === 2 && chosen && !chosen.once) trade(Number(selection));
    else qm.dispose();
}

function trade(count) {
    var lines = [[chosen.item, count]];
    for (var i = 0; i < chosen.parts.length; i++) {
        if (!qm.haveItem(chosen.parts[i][0], chosen.parts[i][1] * count)) {
            qm.sendOk("You need " + chosen.parts[i][1] * count + " #b#t" + chosen.parts[i][0] + "##k for that.");
            return;
        }
        lines.push([chosen.parts[i][0], -chosen.parts[i][1] * count]);
    }
    if (!qm.exchange(lines)) { qm.sendOk("Please make room in your inventory first."); return; }
    if (chosen.once) {
        var list = qm.getQuestProgress(FIRST);
        qm.setQuestProgress(list ? list + "," + chosen.item : String(chosen.item), FIRST);
    }
    qm.sendOk("Here you are: #b#t" + chosen.item + "##k x " + count + ".");
}
