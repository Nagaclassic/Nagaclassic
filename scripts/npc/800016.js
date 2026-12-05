// Credits: NagasakiGG
// Maple Administrator in the Truth Booth (89000000): takes a GM back to The Manager's Room.
function start() {
    if (cm.getPlayer().isGM()) cm.sendYesNo("Do you want to go back to #bThe Manager's Room#k?");
    else cm.sendOk("Be careful not to end up in the Truth Booth.");
}

function action(mode, type, selection) {
    if (mode === 1 && cm.getPlayer().isGM()) cm.warp(900000000);
    else cm.dispose();
}
