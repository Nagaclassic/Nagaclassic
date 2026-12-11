// Credits: NagasakiGG
// Hidden portal q600007pt on map 10002004: the place quest 600007 ([Event] mark trail) sends the player to. Reaching it
// gives the quest's reward (WZ rewardSummary: 2430050 x1, not in Act) and completes the quest.
function enter(pi) {
    if (!pi.isQuestStarted(600007)) return false;
    if (!pi.canHold(2430050, 1)) {
        pi.sendNotice("Make room in your inventory first.");
        return false;
    }
    if (!pi.completeQuest(600007)) return false;
    pi.gainItem(2430050, 1, true);
    return false;
}
