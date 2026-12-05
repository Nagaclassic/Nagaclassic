// Credits: NagasakiGG
// Regular Cab: Sleepywood. Fares: no v70 model, chosen here (Classic WZ has none).
var maps = [10000000, 10004000, 10002000, 10001000, 10003000];
var cost = [1200, 1200, 1200, 1200, 1200];
var status = 0;
var selected = -1;

// Beginners pay 10 percent.
function fare(i) {
    return cm.getJob() === 0 ? cost[i] / 10 : cost[i];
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
        var text = cm.getJob() === 0 ? "We have a special 90% discount for beginners. " : "";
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
