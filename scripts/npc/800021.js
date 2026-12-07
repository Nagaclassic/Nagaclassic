// Credits: NagasakiGG
// Growlie - Primrose Hill boss/objective NPC (80003000)
var RICE_CAKE = 4001023;
var SEEDS = [4001017, 4001018, 4001019, 4001020, 4001021, 4001022];

function start() {
    var eim = cm.getEventInstance();
    if (eim == null) {
        cm.sendYesNo("This hill is currently inactive. Would you like to leave to the exit room?");
        return;
    }
    if (eim.getProperty("stage") === "clear") {
        cm.warp(80003300, 1);
        cm.dispose();
        return;
    }
    if (!cm.isLeader()) {
        cm.sendOk("Grr... Gather #b6 Primrose Seeds#k by hitting the evening primrose plants, drop them around the hill to bloom all 6 Moonflowers, and bring my #b10 Moon Bunny's Rice Cakes#k to your party leader!");
        cm.dispose();
        return;
    }
    if (!cm.haveItem(RICE_CAKE, 10)) {
        cm.sendOk("Bring me #b10 #t" + RICE_CAKE + "#s#k! Hit the plants around the hill for seeds, drop each color onto its matching Moonflower around the center platform to summon the Moon Bunny, and protect it while it makes Rice Cakes.");
        cm.dispose();
        return;
    }
    cm.gainItem(RICE_CAKE, -10);
    cm.eventAction("clear");
    for (var i = 0; i < SEEDS.length; i++) {
        eim.removeAllPartyItems(SEEDS[i]);
    }
    eim.removeAllPartyItems(RICE_CAKE);
    eim.givePartyExp(1600);
    // Source: MeowDB (max 3 daily clears, stored in Quest-Info-Record 99001)
    eim.recordPartyDailyClear(99001);
    eim.broadcastMessage("Mmm, delicious Rice Cakes! Everyone earned 1,600 EXP!");
    eim.warpParty(80003300, 1);
    eim.dispose();
    cm.dispose();
}

function action(mode, type, selection) {
    if (mode === 1) {
        cm.warp(80003300, 1);
    }
    cm.dispose();
}
