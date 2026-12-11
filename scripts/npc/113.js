// Credits: NagasakiGG
// Mariel (Guild Manager), Guild Headquarters 10000004: founds, expands and dissolves guilds (MoopleDEV 2010007).
var status = 0;
var choice = -1;

function start() {
    if (cm.getPlayer().getGuildId() <= 0) {
        cm.sendSimple("Interested in founding a guild?\r\n#b#L0#I want to found a guild.#l\r\n#L1#What is a guild?#l");
    } else if (cm.isGuildMaster()) {
        cm.sendSimple("What can I do for your guild?\r\n#b#L2#Expand the guild (" + cm.getGuildCapacity() + "/" + cm.getGuildMaxCapacity() + " places)#l\r\n#L3#Dissolve the guild#l\r\n#L1#What is a guild?#l");
    } else {
        cm.sendOk("You already belong to a guild. Only the Guild Master can expand or dissolve it.");
        cm.dispose();
    }
}

function action(mode, type, selection) {
    if (mode != 1) {
        cm.dispose();
        return;
    }
    status++;
    if (status == 1) {
        choice = selection;
        if (choice == 1) {
            cm.sendOk("A guild is a group of adventurers who share your resolve. A guild starts with 20 places, and I can add 5 more at a time up to " + cm.getGuildMaxCapacity() + ". Members chat with #b/g#k, and #p114# designs the emblem and the guild tag.");
            cm.dispose();
        } else if (choice == 0) {
            if (cm.getLevel() < cm.getGuildMinLevel()) {
                cm.sendOk("You must be at least level " + cm.getGuildMinLevel() + " to found a guild.");
                cm.dispose();
            } else if (cm.getMeso() < cm.getGuildCreationCost()) {
                cm.sendOk("Founding a guild costs #b" + format(cm.getGuildCreationCost()) + " mesos#k. You do not have enough mesos.");
                cm.dispose();
            } else {
                cm.sendYesNo("Founding a guild costs #b" + format(cm.getGuildCreationCost()) + " mesos#k. You will write the guild name into the contract. Do you want to continue?");
            }
        } else if (choice == 2) {
            if (cm.getGuildCapacity() >= cm.getGuildMaxCapacity()) {
                cm.sendOk("Your guild already has the most places a guild can have.");
                cm.dispose();
            } else if (cm.getMeso() < cm.getGuildExpansionCost()) {
                cm.sendOk("Five more places cost #b" + format(cm.getGuildExpansionCost()) + " mesos#k. You do not have enough mesos.");
                cm.dispose();
            } else {
                cm.sendYesNo("Five more places cost #b" + format(cm.getGuildExpansionCost()) + " mesos#k. Do you want to expand the guild?");
            }
        } else if (choice == 3) {
            if (cm.getGuildMemberCount() > 1) {
                cm.sendOk("A guild can only be dissolved when the Guild Master is its last member. Hand the guild over or let the members leave first.");
                cm.dispose();
            } else {
                cm.sendYesNo("Do you really want to dissolve your guild? This cannot be undone.");
            }
        } else {
            cm.dispose();
        }
    } else if (status == 2) {
        if (choice == 0) {
            cm.showGuildCreation();
        } else if (choice == 2) {
            cm.showGuildExpansion();
        } else if (choice == 3) {
            cm.showGuildDissolve();
        }
        cm.dispose();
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
