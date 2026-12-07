// Credits: NagasakiGG
// Tory - Henesys Party Quest (Moon Bunny's Rice Cake) entry & Primrose Seed reward exchange
var MAX_LEVEL = 100; // constants.ExpTable.MAX_LEVEL
var status = 0;
var REWARD_SEED = 4000159;
var PRIZES = [
    [2020024, 5, 1],  // Moon Bunny's Rice Cake x5 (+300 MP) - 1 Primrose Seed
    [2020025, 3, 2],  // Flower Rice Cake x3 (+5 ACC 10m) - 2 Primrose Seeds
    [2020026, 3, 2],  // Fullmoon Rice Cake x3 (+5 EVA 10m) - 2 Primrose Seeds
    [1003001, 1, 10], // Moon Bunny Hat - 10 Primrose Seeds
    [3000053, 1, 30]  // Moon Bunny Statue - 30 Primrose Seeds
];

function start() {
    if (cm.getMapId() === 80003100 || cm.getMapId() === 80003400) {
        cm.sendYesNo("Do you want to return to Henesys Park?");
        status = 90;
        return;
    }
    cm.sendSimple("Hello! I am Tory. Growlie on Primrose Hill is hungry for Moon Bunny's Rice Cakes!\r\n#b#L0#Enter Primrose Hill (Henesys PQ, Lv. 10+, 2-6 players)#l\r\n#L1#Exchange #t" + REWARD_SEED + "#s for rewards#l#k");
}

function action(mode, type, selection) {
    if (mode !== 1) {
        cm.dispose();
        return;
    }
    if (status === 90) {
        cm.warp(10001050, 0);
        cm.dispose();
        return;
    }
    status++;
    if (status === 1) {
        if (selection === 0) {
            var check = cm.checkParty(2, 6, 10, MAX_LEVEL);
            if (check === "NO_PARTY") {
                cm.sendOk("You need a party of 2 to 6 players at Level 10 or higher to enter Primrose Hill.");
                cm.dispose();
                return;
            }
            if (check === "NOT_LEADER") {
                cm.sendOk("Please have your party leader speak to me.");
                cm.dispose();
                return;
            }
            if (check === "WRONG_SIZE") {
                cm.sendOk("Your party must have between 2 and 6 members.");
                cm.dispose();
                return;
            }
            if (check === "MISSING_MEMBER") {
                cm.sendOk("All party members must be here in Henesys Park on the same channel.");
                cm.dispose();
                return;
            }
            if (check === "WRONG_LEVEL") {
                cm.sendOk("All party members must be at least Level 10.");
                cm.dispose();
                return;
            }
            if (cm.isEventActive("HenesysPQ")) {
                cm.sendOk("Another party is already inside Primrose Hill right now. Please wait or switch channels.");
                cm.dispose();
                return;
            }
            if (!cm.startPartyQuest("HenesysPQ")) {
                cm.sendOk("Unable to start the party quest right now.");
            }
            cm.dispose();
        } else {
            var owned = cm.getPlayer().getItemQuantity(REWARD_SEED, false);
            var text = "You currently have #b" + owned + " #t" + REWARD_SEED + "##k. Which reward would you like?#b";
            for (var i = 0; i < PRIZES.length; i++) {
                var p = PRIZES[i];
                text += "\r\n#L" + i + "##i" + p[0] + "# #t" + p[0] + "# x" + p[1] + " (" + p[2] + " #t" + REWARD_SEED + "#)#l";
            }
            cm.sendSimple(text + "#k");
        }
    } else if (status === 2) {
        if (selection < 0 || selection >= PRIZES.length) {
            cm.dispose();
            return;
        }
        var prize = PRIZES[selection];
        if (!cm.haveItem(REWARD_SEED, prize[2])) {
            cm.sendOk("You need #b" + prize[2] + " #t" + REWARD_SEED + "##k for that reward.");
            cm.dispose();
            return;
        }
        if (!cm.canHold(prize[0], prize[1])) {
            cm.sendOk("Please make room in your inventory first.");
            cm.dispose();
            return;
        }
        cm.gainItem(REWARD_SEED, -prize[2]);
        cm.gainItem(prize[0], prize[1]);
        cm.sendOk("Enjoy your #b" + prize[1] + "x #t" + prize[0] + "##k!");
        cm.dispose();
    } else {
        cm.dispose();
    }
}
