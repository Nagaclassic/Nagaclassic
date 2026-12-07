// Credits: NagasakiGG
// Companion's Magic Box (2430000) - reward list not yet verified from WZ/MeowDB
var BOX = 2430000;

function start() {
    if (!cm.haveItem(BOX, 1)) {
        cm.dispose();
        return;
    }
    cm.sendOk("not available yet");
    cm.dispose();
}
