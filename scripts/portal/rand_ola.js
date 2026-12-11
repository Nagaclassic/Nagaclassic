// Credits: NagasakiGG
// Up and Up <Level 1-3> (90040101-90040103) portals ch00..: each portal is a gamble. One try in as many portals as
// the level has leads on (level 1 and 2 to the next level's start00, level 3 to the event reward map 90050001);
// every other try drops the player back to this level's start00 (portal 0 is the map's spawn).
var NEXT = {90040101: [90040102, 0], 90040102: [90040103, 0], 90040103: [90050001, 0]};
var PORTALS = {90040101: 5, 90040102: 8, 90040103: 16};

function enter(pi) {
    var map = Number(pi.getMapId());
    if (!NEXT[map]) return false;
    if (Math.floor(Math.random() * PORTALS[map]) === 0) {
        pi.warp(NEXT[map][0], NEXT[map][1]);
    } else {
        pi.warp(map, startPortal(map));
    }
    return true;
}

// start00 is portal 13 on level 1 and portal 1 on levels 2 and 3 (Map.wz).
function startPortal(map) {
    return map === 90040101 ? 13 : 1;
}
