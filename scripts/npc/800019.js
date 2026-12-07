// Credits: NagasakiGG
// Tory - Henesys Party Quest (Moon Bunny's Rice Cake) entry
var status = 0;

function start() {
    if (cm.getMapId() === 80003100 || cm.getMapId() === 80003400) {
        cm.sendYesNo("Do you want to return to Henesys Park?");
        status = 90;
        return;
    }
    // Source: MeowDB
    cm.sendSimple("Hello! I am Tory. Growlie on Primrose Hill is hungry for Moon Bunny's Rice Cakes!\r\n#b#L0#Enter Primrose Hill (Henesys PQ, Lv. 11+, 3 players, max 3/day)#l#k");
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
    if (status === 1 && selection === 0) {
        // Source: MeowDB
        var check = cm.checkParty(3, 3, 11, cm.getMaxLevel());
        if (check === "NO_PARTY") {
            cm.sendOk("You need a party of 3 players at Level 11 or higher to enter Primrose Hill.");
            cm.dispose();
            return;
        }
        if (check === "NOT_LEADER") {
            cm.sendOk("Please have your party leader speak to me.");
            cm.dispose();
            return;
        }
        if (check === "WRONG_SIZE") {
            cm.sendOk("Your party must have exactly 3 members.");
            cm.dispose();
            return;
        }
        if (check === "MISSING_MEMBER") {
            cm.sendOk("All party members must be here in Henesys Park on the same channel.");
            cm.dispose();
            return;
        }
        if (check === "WRONG_LEVEL") {
            cm.sendOk("All party members must be at least Level 11.");
            cm.dispose();
            return;
        }
        if (cm.isPartyDailyLimitReached(800019, 3)) {
            cm.sendOk("A party member has already cleared Moon Bunny's Rice Cake 3 times today.");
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
        cm.dispose();
    }
}
