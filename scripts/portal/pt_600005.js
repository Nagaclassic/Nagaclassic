// Credits: NagasakiGG
// Hidden portal q600005pt on map 10000021: the place quest 600005 ([Event] mark trail) sends the player to. Reaching it
// gives the quest's reward (WZ rewardSummary: 2430048 x1, not in Act) and completes the quest.
function enter(pi) {
    if (!pi.isQuestStarted(600005)) return false;
    if (!pi.canHold(2430048, 1)) {
        pi.sendNotice("Make room in your inventory first.");
        return false;
    }
    if (!pi.completeQuest(600005)) return false;
    pi.gainItem(2430048, 1, true);
    return false;
}
