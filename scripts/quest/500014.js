// Credits: NagasakiGG
// [Event] Escaped Thanksgiving Turkey (Quest.wz 500014, Check/0 startscript q500014s) at Grandma Benson (900027). She only explains
// the event: the quest has no demands, rewards or text in progress (QuestInfo/1), so accepting also completes it.
var status = -1;

function start(mode, type, selection) {
    if (Number(mode) !== 1) { qm.dispose(); return; }
    status++;
    if (status === 0) qm.sendAcceptDecline(qm.getQuestSummary(0));
    else if (status === 1) qm.sendOk(qm.startQuest() && qm.completeQuest(500014) ? qm.getQuestSummary(2) : "This quest cannot be started right now.");
    else qm.dispose();
}
