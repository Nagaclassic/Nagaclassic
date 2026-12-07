// Credits: NagasakiGG
// Timmy - Henesys PQ exit & shortcut NPC (80003100, 80003200, 80003300)
var ITEMS = [4001017, 4001018, 4001019, 4001020, 4001021, 4001022, 4001023];
var status = 0;

function clearPqItems() {
    for (var i = 0; i < ITEMS.length; i++) {
        cm.removeAll(ITEMS[i]);
    }
}

function start() {
    if (cm.getMapId() === 80003300) {
        cm.sendNext("Thanks for visiting Primrose Hill! I will send you back to Henesys Park now.");
    } else {
        cm.sendYesNo("Do you want to return to Henesys Park?");
    }
}

function action(mode, type, selection) {
    if (mode !== 1) {
        cm.dispose();
        return;
    }
    status++;
    if (status === 1) {
        clearPqItems();
        cm.warp(10001050, 0);
        cm.dispose();
    } else {
        cm.dispose();
    }
}
