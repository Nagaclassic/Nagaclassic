// Credits: NagasakiGG
// Free Market Entrance (80002000) portal out00: back to the market the player came from; Henesys Market when unknown.
function enter(pi) {
    var perion = Number(pi.getSavedLocation("FREE_MARKET")) === 10004000;
    // st00 next to each market portal: Perion portal 16, Henesys Market portal 13.
    pi.warp(perion ? 10004000 : 10001040, perion ? 16 : 13);
    return true;
}
