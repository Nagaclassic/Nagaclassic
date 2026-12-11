function start() {
    if (!isChristmasHill(cm.getMapId())) {
        cm.dispose();
        return;
    }
    cm.sendYesNo("Would you like to return to Happyville?");
}

function action(mode, type, selection) {
    if (mode == 1 && isChristmasHill(cm.getMapId())) {
        cm.warp(91000000, 0);
    }
    cm.dispose();
}

function isChristmasHill(mapId) {
    return mapId >= 91000002 && mapId <= 91000016;
}
