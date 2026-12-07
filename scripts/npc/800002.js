// Credits: NagasakiGG
// Nella - Kerning PQ helper & exit NPC (80000000..80000600)
var status = 0;

function start() {
    if (cm.getMapId() === 80000600) {
        cm.sendNext("You did great in the First Accompaniment! Let me send you back to Kerning City.");
    } else if (cm.getMapId() === 80000500) {
        cm.sendYesNo("This is the Bonus Stage! Do you want to leave early and return to the exit room?");
    } else {
        cm.sendYesNo("Do you wish to quit the Party Quest and leave right now?");
    }
}

function action(mode, type, selection) {
    if (mode !== 1) {
        cm.dispose();
        return;
    }
    status++;
    if (status === 1) {
        cm.removeAll(4001001);
        cm.removeAll(4001002);
        if (cm.getMapId() === 80000600) {
            cm.warp(10003000, 0);
        } else {
            cm.warp(80000600, 1);
        }
        cm.dispose();
    } else {
        cm.dispose();
    }
}
