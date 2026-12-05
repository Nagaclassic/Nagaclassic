// Credits: NagasakiGG
// Grandma Benson (Thanksgiving event): with 500013 in progress she opens the exchange (scripts/quest/500013.js),
// which her quest bulb does not offer (disableAtNPC).
function start() {
    if (cm.getQuestStatus(500013) === 1) cm.completeQuest(500013);
    // Given up before: she starts it again.
    else if (cm.getQuestStatus(500012) === 2 && cm.forceStartQuest(500013)) cm.sendOk(cm.getQuestSummary(500013, 1));
    else cm.sendOk("I love to cook, but I need ingredients!");
}
