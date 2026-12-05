// Credits: NagasakiGG
// [Event] Moon Bunny's Rice Cake (Quest.wz 500015, Check/0 startscript q500015s) at NPC 800019. The NPC only explains the event:
// the quest has no demands, rewards or text in progress (QuestInfo/1), so accepting also completes it.
var status = -1;

function start(mode, type, selection) {
    if (Number(mode) !== 1) { qm.dispose(); return; }
    status++;
    if (status === 0) qm.sendAcceptDecline(qm.getQuestSummary(0));
    else if (status === 1) qm.sendOk(qm.startQuest() && qm.completeQuest(500015) ? qm.getQuestSummary(2) : "This quest cannot be started right now.");
    else qm.dispose();
}
