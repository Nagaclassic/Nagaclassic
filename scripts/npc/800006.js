// Credits: NagasakiGG
// Warrior Job Instructor inside the hidden map of the 2nd job test (quest 20002): the only way out. The other Warrior Job Instructor
// (514) outside takes the marbles, as Quest.wz names them for the completion.
var MARBLE = 4031017, MARBLES = 30, OUTSIDE = 10004023;

function start() {
    if (cm.haveItem(MARBLE, MARBLES)) cm.sendNext("Ohhhhh.. you collected all " + MARBLES + " Dark Marbles!! It should have been difficult.. just incredible! I'll take you out. Show them to my colleague outside.");
    else cm.sendYesNo("You will have to collect " + MARBLES + " #b#t" + MARBLE + "##k. If you're having problems, you can leave, come back and try again. Do you want to get out of here?");
}

function action(mode, type, selection) {
    if (Number(mode) === 1) cm.warp(OUTSIDE, 6); // portal job00, beside the instructor
    cm.dispose();
}
