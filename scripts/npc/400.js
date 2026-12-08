// Credits: NagasakiGG
// Regular Cab: Kerning City. Fares: MoopleEurope-v70 1052016.js (Classic WZ has none).
var maps = [10000000, 10004000, 10002000, 10001000];
var cost = [1000, 800, 1200, 1000];
var status = 0;
var selected = -1;

// Citizens receive grade-scaled town discount when not using the 90% beginner fare (Source: MeowDB).
var TOWN = 2;

function fare(i) {
    return cm.getJob() === 0 ? cost[i] / 10 : cm.citizenshipShopPrice(TOWN, cost[i]);
}

function start() {
    cm.sendNext("Hello, I drive the Regular Cab. If you want to go from town to town safely and fast, then ride our cab. We'll gladly take you to your destination with an affordable price.");
}

function action(mode, type, selection) {
    if (mode === -1) {
        cm.dispose();
        return;
    }
    if (mode === 0) {
        cm.sendOk("There's a lot to see in this town, too. Come back and find us when you need to go to a different town.");
        cm.dispose();
        return;
    }
    status++;
    if (status === 1) {
        var beginner = cm.getJob() === 0;
        var text = beginner ? "We have a special 90% discount for beginners. "
                : (cm.getCitizenshipTown() === TOWN ? "Your citizenship discount has been applied. " : "");
        text += "Choose your destination, for fees will change from place to place.#b";
        for (var i = 0; i < maps.length; i++) {
            text += "\r\n#L" + i + "##m" + maps[i] + "# (" + fare(i) + " mesos)#l";
        }
        cm.sendSimple(text + "#k");
    } else if (status === 2) {
        selected = selection;
        cm.sendYesNo("You don't have anything else to do here, huh? Do you really want to go to #b#m" + maps[selected] + "##k? It'll cost you #b" + fare(selected) + " mesos#k.");
    } else {
        if (cm.gainMeso(-fare(selected))) {
            cm.warp(maps[selected], 0);
        } else {
            cm.sendOk("You don't have enough mesos. Sorry to say this, but without them, you won't be able to ride the cab.");
        }
        cm.dispose();
    }
}
