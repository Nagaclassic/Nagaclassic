// Credits: NagasakiGG
// Inky (Guild Emblem Artist), Guild Headquarters 10000004: designs the guild emblem (MoopleDEV 2010008).
function start() {
    if (cm.getPlayer().getGuildId() <= 0) {
        cm.sendOk("Looking to get a guild mark made? You need to be in a guild first.");
        cm.dispose();
    } else if (cm.getPlayer().getGuildRank() != 1) {
        cm.sendOk("Only the Guild Master can change the guild emblem.");
        cm.dispose();
    } else if (cm.getMeso() < cm.getGuildEmblemCost()) {
        cm.sendOk("A guild emblem costs #b" + format(cm.getGuildEmblemCost()) + " mesos#k. You do not have enough mesos.");
        cm.dispose();
    } else {
        cm.sendYesNo("Looking to get a guild mark made? You've come to the right place. A custom emblem costs #b" + format(cm.getGuildEmblemCost()) + " mesos#k. Do you want to design one?");
    }
}

function action(mode, type, selection) {
    if (mode == 1) {
        cm.showGuildEmblem();
    }
    cm.dispose();
}

function format(amount) {
    return String(amount).replace(/\B(?=(\d{3})+(?!\d))/g, ",");
}
