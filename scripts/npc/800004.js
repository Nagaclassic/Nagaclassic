// Credits: NagasakiGG
// Magician Job Instructor inside the hidden map of the 2nd job test (quest 20102): the only way out. The other Magician Job Instructor
// (319) outside takes the marbles, as Quest.wz names them for the completion.
var MARBLE = 4031019, MARBLES = 30, OUTSIDE = 10002070;

function start() {
    if (cm.haveItem(MARBLE, MARBLES)) cm.sendNext("Ohhhhh.. you collected all " + MARBLES + " Dark Marbles!! It should have been difficult.. just incredible! I'll take you out. Show them to my colleague outside.");
    else cm.sendYesNo("You will have to collect " + MARBLES + " #b#t" + MARBLE + "##k. If you're having problems, you can leave, come back and try again. Do you want to get out of here?");
}

function action(mode, type, selection) {
    if (Number(mode) === 1) cm.warp(OUTSIDE, 32); // portal job00, beside the instructor
    cm.dispose();
}
