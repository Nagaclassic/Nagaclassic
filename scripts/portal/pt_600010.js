// Credits: NagasakiGG
// Hidden portal q600010pt on map 10005070: the place quest 600010 ([Event] mark trail) sends the player to. Reaching it
// gives the quest's reward (WZ rewardSummary: 1002994 x1, not in Act) and completes the quest.
function enter(pi) {
    if (!pi.isQuestStarted(600010)) return false;
    if (!pi.canHold(1002994, 1)) {
        pi.sendNotice("Make room in your inventory first.");
        return false;
    }
    if (!pi.completeQuest(600010)) return false;
    pi.gainItem(1002994, 1, true);
    return false;
}
