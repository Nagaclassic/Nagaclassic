var ELLINIA = 10002000;

function start() {
    cm.sendYesNo("Would you like to return to #m" + ELLINIA + "#?");
}

function action(mode, type, selection) {
    if (Number(mode) === 1) {
        cm.warp(ELLINIA, 0);
    }
    cm.dispose();
}
