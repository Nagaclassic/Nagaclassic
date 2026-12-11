// Credits: NagasakiGG
// Hidden portal q600009pt on map 10004091: the place quest 600009 ([Event] mark trail) sends the player to. Reaching it
// gives the quest's reward (WZ rewardSummary: 2430052 x1, not in Act) and completes the quest.
function enter(pi) {
    if (!pi.isQuestStarted(600009)) return false;
    if (!pi.canHold(2430052, 1)) {
        pi.sendNotice("Make room in your inventory first.");
        return false;
    }
    if (!pi.completeQuest(600009)) return false;
    pi.gainItem(2430052, 1, true);
    return false;
}
