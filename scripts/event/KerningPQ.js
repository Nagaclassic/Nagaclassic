// Credits: NagasakiGG
// First Accompaniment (Kerning City Party Quest) - Event instance
var STAGES = [80000000, 80000100, 80000200, 80000300, 80000400];
var BONUS_MAP = 80000500;
var EXIT_MAP = 80000600;
var COUPON = 4001001;
var PASS = 4001002;

function pickCombo(total, pick) {
    var pool = [];
    for (var i = 0; i < total; i++) {
        pool.push(i);
    }
    var chosen = [];
    while (chosen.length < pick && pool.length > 0) {
        var idx = Math.floor(Math.random() * pool.length);
        chosen.push(pool.splice(idx, 1)[0]);
    }
    chosen.sort(function (a, b) { return a - b; });
    return chosen.join(",");
}

function setup() {
    for (var i = 0; i < STAGES.length; i++) {
        eim.clearDrops(STAGES[i]);
    }
    eim.clearDrops(BONUS_MAP);
    eim.setProperty("stage", "1");
    eim.setProperty("stage1clear", "false");
    eim.setProperty("stage2clear", "false");
    eim.setProperty("stage3clear", "false");
    eim.setProperty("stage4clear", "false");
    eim.setProperty("stage5clear", "false");
    eim.setProperty("stage2_combo", pickCombo(4, 3));
    eim.setProperty("stage3_combo", pickCombo(5, 3));
    eim.setProperty("stage4_combo", pickCombo(6, 3));
    eim.setTimeout(30 * 60 * 1000);
    return true;
}

function playerEntry(playerName) {
    eim.warpPlayer(playerName, 80000000, 1);
    eim.removeAllPartyItems(COUPON);
    eim.removeAllPartyItems(PASS);
}

function playerAction(playerName, action) {
    if (action === "start_bonus") {
        eim.setProperty("stage", "bonus");
        eim.setTimeout(60 * 1000);
        eim.broadcastMessage("Bonus stage! Hunt mushrooms for 60 seconds or speak to Nella to leave.");
    }
}

function changedMap(playerName, mapId) {
    var inside = (mapId >= 80000000 && mapId <= 80000500);
    if (!inside) {
        if (eim.getProperty("stage") !== "bonus" && eim.getPlayerCount() <= 4) {
            eim.broadcastMessage(playerName + " has left the party quest.");
        }
    }
}

function playerLeft(playerName, reason) {
    if (eim.isDisposed()) {
        return;
    }
    if (eim.getProperty("stage") !== "bonus" && eim.getPlayerCount() < 4) {
        eim.broadcastMessage("A party member left before finishing. Moving everyone to the exit.");
        warpAllOut();
        eim.dispose();
    }
}

function playerDisconnected(playerName) {
    playerLeft(playerName, "disconnected");
}

function scheduledTimeout() {
    if (!eim.isDisposed()) {
        if (eim.getProperty("stage") === "bonus") {
            eim.broadcastMessage("Bonus time is over! Warping to the exit.");
        } else {
            eim.broadcastMessage("Time limit expired! Warping to the exit.");
        }
        warpAllOut();
    }
}

function finished(reason) {
    for (var i = 0; i < STAGES.length; i++) {
        eim.clearDrops(STAGES[i]);
    }
    eim.clearDrops(BONUS_MAP);
}

function warpAllOut() {
    eim.removeAllPartyItems(COUPON);
    eim.removeAllPartyItems(PASS);
    eim.warpParty(EXIT_MAP, 1);
}
