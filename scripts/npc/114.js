// Credits: NagasakiGG
// Inky (Guild Emblem Artist), Guild Headquarters 10000004: guild emblem and guild tag (MoopleDEV 2010008).
var status = 0;
var choice = -1;

function start() {
    if (cm.getPlayer().getGuildId() <= 0) {
        cm.sendOk("Looking to get a guild mark made? You need to be in a guild first.");
        cm.dispose();
        return;
    }
    var menu = "Looking to get a guild mark made? You've come to the right place.\r\n#b";
    if (cm.hasGuildEmblemPermission()) {
        menu += "#L0#Design a custom emblem (" + format(cm.getGuildEmblemCost()) + " mesos)#l\r\n";
        menu += "#L1#Draw a random emblem (" + format(cm.getGuildRandomEmblemCost()) + " mesos)#l\r\n";
        if (cm.hasGuildEmblem()) {
            menu += "#L2#Remove the emblem#l\r\n";
        }
    }
    if (cm.isGuildMaster()) {
        menu += "#L3#Guild Tag for " + cm.getGuildTagDays() + " days (" + format(cm.getGuildTagCost()) + " mesos)#l";
    }
    if (menu.indexOf("#L") < 0) {
        cm.sendOk("Your rank may not change the guild emblem. Ask your Guild Master.");
        cm.dispose();
        return;
    }
    cm.sendSimple(menu);
}

function action(mode, type, selection) {
    if (mode != 1) {
        cm.dispose();
        return;
    }
    status++;
    if (status == 1) {
        choice = selection;
        var cost = [cm.getGuildEmblemCost(), cm.getGuildRandomEmblemCost(), 0, cm.getGuildTagCost()][choice];
        if (cost == null) {
            cm.dispose();
        } else if (cm.getMeso() < cost) {
            cm.sendOk("That costs #b" + format(cost) + " mesos#k. You do not have enough mesos.");
            cm.dispose();
        } else {
            if (choice == 0) {
                cm.showGuildEmblem();
            } else if (choice == 1) {
                cm.showGuildRandomEmblem();
            } else if (choice == 2) {
                cm.showGuildEmblemDelete();
            } else {
                cm.showGuildTag();
            }
            cm.dispose();
        }
    }
}

// Nashorn doubles the separator of an empty-match regex replace, so the groups are joined by hand.
function format(amount) {
    var digits = String(amount);
    var out = "";
    while (digits.length > 3) {
        out = "," + digits.substring(digits.length - 3) + out;
        digits = digits.substring(0, digits.length - 3);
    }
    return digits + out;
}
