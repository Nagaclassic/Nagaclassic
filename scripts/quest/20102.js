// Credits: NagasakiGG
// Test of Qualification (Magician, Quest.wz 20102, scripts q20102s/e/f) at the Magician Job Instructor (319). The WZ data has no
// dialogue; the texts and the course follow MoopleDEV's Magician job instructor: 30 Dark Marbles from the monsters of a hidden map.
var MARBLE = 4031019, MARBLES = 30, ROOM = 80001100;
var pages = [
    "Alright, I'll explain the test to you. Don't sweat it too much, it's not that complicated.",
    "I'll send you to a hidden map. You'll see monsters you don't normally see. They look the same like the regular ones, but with a totally different attitude.",
    "You'll be able to acquire a marble called #b#t" + MARBLE + "##k while knocking down those monsters. It is a special marble made out of their sinister, evil minds. Collect " + MARBLES + " of those, and then go talk to a colleague of mine in there.",
    "Are you ready? If you die in there, you lose experience and have to start from here again, with the marbles you already have. Do you want to go for it now?"
];
var status = -1;

function start(mode, type, selection) {
    if (Number(mode) < 0) { qm.dispose(); return; }
    if (Number(mode) === 0) {
        if (status < 1 || status >= pages.length - 1) { qm.dispose(); return; }
        status--;
    } else status++;
    if (status === pages.length - 1) qm.sendAcceptDecline(pages[status]);
    else if (status < pages.length) { if (status > 0) qm.sendNextPrev(pages[status]); else qm.sendNext(pages[status]); }
    else if (status === pages.length) {
        if (qm.startQuest()) qm.sendNext("Alright, I'll let you in! Defeat the monsters inside, collect " + MARBLES + " Dark Marbles, then strike up a conversation with a colleague of mine inside. Best of luck to you.");
        else qm.sendOk("You cannot take the test right now.");
    } else enter();
}

function enter() {
    if (Number(qm.getQuestStatus()) === 1) qm.warp(ROOM, 0);
    qm.dispose();
}

function end(mode, type, selection) {
    if (Number(mode) !== 1) { qm.dispose(); return; }
    status++;
    if (status === 0) {
        if (qm.haveItem(MARBLE, MARBLES)) qm.sendNext("Ohhhhh.. you collected all " + MARBLES + " Dark Marbles!! It should have been difficult.. just incredible! Alright. You've passed the test.");
        else qm.sendYesNo("You don't have " + MARBLES + " #b#t" + MARBLE + "##k yet. Do you want to go back to the hidden map?");
    } else if (!qm.haveItem(MARBLE, MARBLES)) enter();
    else {
        if (qm.completeQuest()) qm.exchange([[MARBLE, -qm.getPlayer().getItemQuantity(MARBLE)]]);
        qm.dispose();
    }
}
