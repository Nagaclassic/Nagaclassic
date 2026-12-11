// q500018s: the WZ has only an introduction and a completion summary, without demands or rewards.
function start(mode, type, selection) {
    if (Number(mode) !== 1) {
        qm.dispose();
    } else if (Number(type) === 0) {
        qm.sendAcceptDecline(qm.getQuestSummary(0));
    } else if (qm.startQuest() && qm.completeQuest(qm.getQuestId())) {
        qm.sendOk(qm.getQuestSummary(2));
    } else {
        qm.dispose();
    }
}
