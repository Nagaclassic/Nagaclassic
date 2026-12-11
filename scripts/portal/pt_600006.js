// Credits: NagasakiGG
// Hidden portal q600006pt on map 10001005: the place quest 600006 ([Event] mark trail) sends the player to. Reaching it
// gives the quest's reward (WZ rewardSummary: 2430049 x1, not in Act) and completes the quest.
function enter(pi) {
    if (!pi.isQuestStarted(600006)) return false;
    if (!pi.canHold(2430049, 1)) {
        pi.sendNotice("Make room in your inventory first.");
        return false;
    }
    if (!pi.completeQuest(600006)) return false;
    pi.gainItem(2430049, 1, true);
    return false;
}
