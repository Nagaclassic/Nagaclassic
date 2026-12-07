// Credits: NagasakiGG
// Henesys PQ Moonflower (1000011) -> fills Full Moon (1000000) and summons Moon Bunny at 6/6
function act() {
    var bloomed = 0;
    for (var id = 1000007; id <= 1000012; id++) {
        if (rm.getReactorState(id) >= 1) {
            bloomed++;
        }
    }
    rm.setReactorState(1000000, bloomed);
    if (bloomed < 6) {
        rm.mapMessage("Moonflower bloomed! (" + bloomed + "/6)");
    } else {
        rm.mapMessage("The Full Moon has risen! Protect the Moon Bunny while it makes Rice Cakes!");
        rm.spawnMonster(800019, -183, -433);
        rm.eventAction("moon_bunny_summoned");
    }
}
