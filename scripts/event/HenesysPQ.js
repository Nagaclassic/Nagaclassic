// Credits: NagasakiGG
// Moon Bunny's Rice Cake (Henesys Party Quest) - Event instance
var MAIN_MAP = 80003000;
var EXIT_MAP = 80003300;
var FAIL_MAP = 10001050;
var MOON_BUNNY = 800019;
var RICE_CAKE = 4001023;
// Mob.wz/0800019.img info/dropItemPeriod = 6 (seconds)
var DROP_INTERVAL_MS = 6000;
var SEEDS = [4001017, 4001018, 4001019, 4001020, 4001021, 4001022];
var moonBunny = null;

function clearAllPqItems() {
    for (var i = 0; i < SEEDS.length; i++) {
        eim.removeAllPartyItems(SEEDS[i]);
    }
    eim.removeAllPartyItems(RICE_CAKE);
}

function setup() {
    moonBunny = null;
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
        moonBunny = eim.findMonster(MAIN_MAP, MOON_BUNNY);
        if (moonBunny == null) {
            moonBunny = eim.spawnMonster(MAIN_MAP, MOON_BUNNY, -183, -433);
        }
        if (moonBunny != null) {
            eim.registerMonster(moonBunny);
        }
        eim.setProperty("stage", "defend");
        eim.schedule("produceRiceCake", DROP_INTERVAL_MS);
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
    if (moonBunny == null || !eim.isMonsterAlive(moonBunny)) {
        return;
    }
    var pos = eim.getMonsterPosition(moonBunny);
    if (pos == null) {
        return;
    }
    eim.dropItem(MAIN_MAP, RICE_CAKE, 1, pos.x, pos.y);
    eim.broadcastMessage("Moon Bunny pounded out a Rice Cake! Collect 10 Rice Cakes for Growlie.");
    eim.schedule("produceRiceCake", DROP_INTERVAL_MS);
}

function monsterKilled(eim, mob) {
    if (eim.isDisposed() || eim.getProperty("stage") !== "defend") {
        return;
    }
    if (moonBunny == null || mob == null || mob.getObjectId() !== moonBunny.getObjectId()) {
        return;
    }
    moonBunny = null;
    eim.cancelSchedule("produceRiceCake");
    eim.stopEventTimer();
    clearAllPqItems();
    eim.broadcastMessage("Moon Bunny was defeated! Returning to Henesys Park.");
    eim.warpParty(FAIL_MAP, 0);
    eim.dispose();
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
    // Source: MeowDB (exact 3 players required)
    if (eim.getProperty("stage") !== "clear" && eim.getPlayerCount() < 3) {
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
