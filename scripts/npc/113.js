// Credits: NagasakiGG
// Mariel (Guild Manager), Guild Headquarters 10000004: founds guilds (MoopleDEV 2010007).
var status = 0;

function start() {
    if (cm.getPlayer().getGuildId() > 0) {
        cm.sendOk("You already belong to a guild. Leave it before you found a new one.");
        cm.dispose();
        return;
    }
    cm.sendSimple("Interested in founding a guild?\r\n#b#L0#I want to found a guild.#l\r\n#L1#What is a guild?#l");
}

function action(mode, type, selection) {
    if (mode != 1) {
        cm.dispose();
        return;
    }
    status++;
    if (status == 1) {
        if (selection == 1) {
            cm.sendOk("A guild is a group of adventurers who share your resolve. Members can see each other in the guild window. The Guild Master leads the guild, and #p114# here designs its emblem.");
            cm.dispose();
        } else if (cm.getLevel() < cm.getGuildMinLevel()) {
            cm.sendOk("You must be at least level " + cm.getGuildMinLevel() + " to found a guild.");
            cm.dispose();
        } else if (cm.getMeso() < cm.getGuildCreationCost()) {
            cm.sendOk("Founding a guild costs #b" + format(cm.getGuildCreationCost()) + " mesos#k. You do not have enough mesos.");
            cm.dispose();
        } else {
            cm.sendYesNo("Founding a guild costs #b" + format(cm.getGuildCreationCost()) + " mesos#k. You will write the guild name into the contract. Do you want to continue?");
        }
    } else if (status == 2) {
        cm.showGuildCreation();
        cm.dispose();
    }
}

function format(amount) {
    return String(amount).replace(/\B(?=(\d{3})+(?!\d))/g, ",");
}
