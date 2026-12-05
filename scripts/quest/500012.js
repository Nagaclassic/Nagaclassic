// Credits: NagasakiGG
// [Event] Thanksgiving Pumpkin Pie (Quest.wz 500012, Check/0 startscript q500012s) at Grandma Benson (900027) in Henesys and
// Kerning City. The dialogue is a server script that the WZ data does not contain: the texts are the quest's own summaries.
// Accepting completes 500012 and starts 500013 (Check/0: 500012 completed), which stays active while the event runs: the
// ingredients drop only with it (Item.wz reqQuestOnProgress 500013), and it holds the exchange.
var NEXT = 500013;
var status = -1;

function start(mode, type, selection) {
    if (Number(mode) !== 1) { qm.dispose(); return; }
    status++;
    if (status === 0) qm.sendAcceptDecline(qm.getQuestSummary(0));
    else if (status === 1) {
        var ready = qm.startQuest() && qm.completeQuest(500012) && qm.startQuest(NEXT);
        qm.sendOk(ready ? qm.getQuestSummary(2) : "This quest cannot be started right now.");
    } else qm.dispose();
}
