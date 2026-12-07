// Credits: NagasakiGG
// Lakelis - Kerning City Party Quest (First Accompaniment) entry NPC
var status = 0;

function start() {
    if (cm.getMapId() !== 10003000) {
        cm.sendOk("Come meet me in Kerning City if you want to challenge the First Accompaniment.");
        cm.dispose();
        return;
    }
    cm.sendNext("Hey, want to test your teamwork? Beyond here lies a tough challenge that requires 4 party members between Levels 21 and 30.");
}

function action(mode, type, selection) {
    if (mode !== 1) {
        cm.dispose();
        return;
    }
    status++;
    if (status === 1) {
        var check = cm.checkParty(4, 4, 21, 30);
        if (check === "NO_PARTY") {
            cm.sendOk("You are not in a party. Form a party of 4 members between Levels 21 and 30.");
            cm.dispose();
            return;
        }
        if (check === "NOT_LEADER") {
            cm.sendOk("Please have your party leader talk to me.");
            cm.dispose();
            return;
        }
        if (check === "WRONG_SIZE") {
            cm.sendOk("Your party must have exactly 4 members.");
            cm.dispose();
            return;
        }
        if (check === "MISSING_MEMBER") {
            cm.sendOk("All 4 party members must be here in Kerning City on the same channel.");
            cm.dispose();
            return;
        }
        if (check === "WRONG_LEVEL") {
            cm.sendOk("Every member in your party must be between Levels 21 and 30.");
            cm.dispose();
            return;
        }
        if (cm.isEventActive("KerningPQ")) {
            cm.sendOk("Another party is already inside right now. Please wait a moment or try another channel.");
            cm.dispose();
            return;
        }
        if (!cm.startPartyQuest("KerningPQ")) {
            cm.sendOk("Unable to enter right now. Please make sure everyone is ready and try again.");
            cm.dispose();
            return;
        }
        cm.dispose();
    } else {
        cm.dispose();
    }
}
