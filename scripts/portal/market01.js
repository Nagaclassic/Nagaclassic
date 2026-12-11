// Credits: NagasakiGG
// Henesys Market (10001040) portal market00: the Free Market Entrance (80002000, portal st00), remembering where the player came from.
function enter(pi) {
    pi.saveLocation("FREE_MARKET");
    pi.warp(80002000, 30);
    return true;
}
