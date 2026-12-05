// Credits: NagasakiGG
// VIP Cab: Lith Harbor to Ant Tunnel Park. Fare: MoopleEurope-v70 1032005.js (Classic WZ has none).
var map = 10005070;
var status = 0;

// Beginners pay 10 percent.
function fare() {
    return cm.getJob() === 0 ? 1000 : 10000;
}

function start() {
    cm.sendNext("Hi there! This cab is for VIP customers only. Instead of just taking you to different towns like the regular cabs, we offer a much better service worthy of VIP class. It's a bit pricey, but we'll take you safely to #b#m" + map + "##k.");
}

function action(mode, type, selection) {
    if (mode === -1) {
        cm.dispose();
        return;
    }
    if (mode === 0) {
        cm.sendOk("This town also has a lot to offer. Find us if and when you feel the need to go to #m" + map + "#.");
        cm.dispose();
        return;
    }
    status++;
    if (status === 1) {
        cm.sendYesNo((cm.getJob() === 0 ? "We have a special 90% discount for beginners. " : "") + "Would you like to go to #b#m" + map + "##k for #b" + fare() + " mesos#k?");
    } else {
        if (cm.gainMeso(-fare())) {
            cm.warp(map, 0);
        } else {
            cm.sendOk("It looks like you don't have enough mesos. Sorry, but you won't be able to use this without them.");
        }
        cm.dispose();
    }
}
