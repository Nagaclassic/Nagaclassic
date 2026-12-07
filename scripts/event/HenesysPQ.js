// Credits: NagasakiGG
// Moon Bunny's Rice Cake (Henesys Party Quest) - Event instance
var MAIN_MAP = 80003000;
var EXIT_MAP = 80003300;
var RICE_CAKE = 4001023;
var SEEDS = [4001017, 4001018, 4001019, 4001020, 4001021, 4001022];

function clearAllPqItems() {
    for (var i = 0; i < SEEDS.length; i++) {
        eim.removeAllPartyItems(SEEDS[i]);
    }
    eim.removeAllPartyItems(RICE_CAKE);
}

function setup() {
    eim.clearDrops(MAIN_MAP);
    eim.resetReactors(MAIN_MAP);
    eim.setProperty("stage", "summon");
    eim.setProperty("cakes", "0");
    eim.setTimeout(10 * 60 * 1000);
    return true;
}

function playerEntry(playerName) {
    eim.warpPlayer(playerName, MAIN_MAP, 1);
    for (var i = 0; i < SEEDS.length; i++) {
        eim.removeAllPartyItems(SEEDS[i]);
    }
    eim.removeAllPartyItems(RICE_CAKE);
}

function playerAction(playerName, action) {
    if (eim.isDisposed()) {
        return;
    }
    if (action === "moon_bunny_summoned" && eim.getProperty("stage") === "summon") {
        eim.setProperty("stage", "defend");
        eim.schedule("produceRiceCake", 10000);
    } else if (action === "clear") {
        eim.setProperty("stage", "clear");
        eim.cancelSchedule("produceRiceCake");
        eim.stopEventTimer();
    }
}

function produceRiceCake() {
    if (eim.isDisposed() || eim.getProperty("stage") !== "defend") {
        return;
    }
    eim.dropItem(MAIN_MAP, RICE_CAKE, 1, -183, -433);
    eim.broadcastMessage("Moon Bunny pounded out a Rice Cake! Collect 10 Rice Cakes for Growlie.");
    eim.schedule("produceRiceCake", 10000);
}

function changedMap(playerName, mapId) {
    if (mapId !== MAIN_MAP && eim.getProperty("stage") !== "clear") {
        eim.broadcastMessage(playerName + " left Primrose Hill.");
    }
}

function playerLeft(playerName, reason) {
    if (eim.isDisposed()) {
        return;
    }
    if (eim.getProperty("stage") !== "clear" && eim.getPlayerCount() < 2) {
        eim.broadcastMessage("Not enough party members remain on Primrose Hill. Returning to exit.");
        clearAllPqItems();
        eim.warpParty(EXIT_MAP, 1);
        eim.dispose();
    }
}

function playerDisconnected(playerName) {
    playerLeft(playerName, "disconnected");
}

function scheduledTimeout() {
    if (!eim.isDisposed()) {
        eim.broadcastMessage("Time limit expired! Moon Bunny vanished.");
        clearAllPqItems();
        eim.warpParty(EXIT_MAP, 1);
    }
}

function finished(reason) {
    eim.cancelSchedule("produceRiceCake");
    eim.clearDrops(MAIN_MAP);
    eim.resetReactors(MAIN_MAP);
}
