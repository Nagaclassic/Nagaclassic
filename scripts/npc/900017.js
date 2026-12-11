var INTRODUCTION = 500018;
var HAPPYVILLE = 91000000;

function start() {
    if (!cm.isQuestInPeriod(INTRODUCTION)) {
        cm.sendOk("Happyville is closed at the moment.");
        return;
    }

    var status = Number(cm.getQuestStatus(INTRODUCTION));
    if (status === 2) {
        cm.sendYesNo("Would you like to go to #m" + HAPPYVILLE + "#?");
    } else if (status === 1) {
        cm.completeQuest(INTRODUCTION);
    } else if (!cm.startQuest(INTRODUCTION)) {
        cm.sendOk(cm.getQuestSummary(INTRODUCTION, 0));
    }
}

function action(mode, type, selection) {
    if (Number(mode) === 1 && cm.isQuestInPeriod(INTRODUCTION)
            && Number(cm.getQuestStatus(INTRODUCTION)) === 2) {
        cm.warp(HAPPYVILLE, 0);
    }
    cm.dispose();
}
