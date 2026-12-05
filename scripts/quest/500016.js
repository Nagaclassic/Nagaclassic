// Credits: NagasakiGG
// [Event] The New Journey Begins (Quest.wz 500016, Check/0 startscript q500016s). An autoStart quest: the
// client offers it with the quest bulb over the character and sends the script start from anywhere;
// Maple Administrator (9010000) offers it too. Say/0 is empty, so the start shows the quest's own summary.
// The host checks the WZ rules (level 10, event period, once per day).
// end(): 30 Maple Leaves (4031151) once a day for the next of 14 gifts; a missed day keeps the place. The gift list is
// not in the WZ data (source: meowdb.com/msclassic/events and henesys.gg, same list). The claimed days are the quest's
// progress value. [item, count, days]: only cash items can be limited, other gifts are permanent here.
var LEAF = 4031151, LEAVES = 30;
var gifts = [
    [[5000034, 1], [2120000, 30], [2000000, 30], [2000003, 30]], [[5130000, 3, 7]], [[2000003, 20]], [[5140000, 1, 7]],
    [[2030000, 5]], [[5070000, 3, 7]], [[2020002, 20]], [[2430043, 3]], [[2000003, 20]], [[5130000, 3, 7]],
    [[2020002, 20]], [[5140000, 1, 7]], [[5070000, 3, 7]], [[5070006, 2, 7]]
];
var status = -1;

function start(mode, type, selection) {
    if (Number(mode) !== 1) { qm.dispose(); return; }
    status++;
    if (status === 0) {
        if (claimed() >= gifts.length) { qm.sendOk("You have already claimed all " + gifts.length + " gifts."); return; }
        qm.sendAcceptDecline(qm.getQuestSummary(0));
    } else if (status === 1) {
        if (qm.startQuest()) qm.sendOk(qm.getQuestSummary(1));
        else qm.sendOk("This quest cannot be started right now.");
    } else qm.dispose();
}

function claimed() { return Number(qm.getQuestProgress() || 0); }

function end(mode, type, selection) {
    if (Number(mode) !== 1) { qm.dispose(); return; }
    status++;
    var day = claimed();
    if (status === 0) {
        if (day >= gifts.length) { qm.sendOk("You have already claimed all " + gifts.length + " gifts."); return; }
        if (!qm.haveItem(LEAF, LEAVES)) { qm.sendOk(qm.getQuestDialogue("stop/item")); return; }
        var text = "Gift of day " + (day + 1) + " for " + LEAVES + " #b#t" + LEAF + "##k:\r\n";
        for (var i = 0; i < gifts[day].length; i++) text += "\r\n#i" + gifts[day][i][0] + "# #t" + gifts[day][i][0] + "# x " + gifts[day][i][1];
        qm.sendNext(text);
    } else if (status === 1 && day < gifts.length) {
        var exchange = [[LEAF, -LEAVES]].concat(gifts[day]);
        if (!qm.canExchange(exchange)) qm.sendOk("Please make room in your inventory first.");
        else if (!qm.completeQuest()) qm.sendOk("This gift cannot be claimed right now.");
        else {
            qm.exchange(exchange);
            qm.setQuestProgress(String(day + 1));
            qm.sendOk(qm.getQuestSummary(2));
        }
    } else qm.dispose();
}
