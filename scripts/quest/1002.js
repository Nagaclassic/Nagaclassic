// Credits: NagasakiGG
// Moople-style quest conversation. The host validates WZ rules and owns inventory changes.
// Roger's Apple has no WZ start text (Say/0 is empty): his quest bulb accepts it directly, and completes it directly
// after the apple is eaten. Only the tutorial hints are shown.
var status = -1;

function start(mode, type, selection) {
    if (Number(mode) !== 1) { qm.dispose(); return; }
    status++;
    if (status === 0) {
        var started = qm.startQuest();
        if (started) qm.sendOk(qm.getQuestSummary(1));
        else qm.sendOk("This quest cannot be started right now.");
    } else qm.dispose();
}

function end(mode, type, selection) {
    if (Number(mode) !== 1) { qm.dispose(); return; }
    status++;
    if (status === 0) {
        if (!qm.tutorialAppleEaten()) {
            qm.sendOk(qm.getQuestDialogue("stop/item"));
            return;
        }
        var completed = qm.completeQuest();
        if (completed) qm.sendOk(qm.getQuestSummary(2));
        else qm.sendOk(qm.getQuestDialogue("stop/item"));
    } else qm.dispose();
}
