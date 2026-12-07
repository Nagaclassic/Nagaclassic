// Credits: NagasakiGG
// Portal PQ_01_nextstage_portal in Kerning PQ Stages 1..5
function enter(pi) {
    var eim = pi.getEventInstance();
    var map = pi.getMapId();
    if (eim == null) {
        pi.sendNotice("You are not in an active party quest.");
        return false;
    }
    var targets = {
        80000000: ["stage1clear", 80000100],
        80000100: ["stage2clear", 80000200],
        80000200: ["stage3clear", 80000300],
        80000300: ["stage4clear", 80000400],
        80000400: ["stage5clear", 80000500]
    };
    var spec = targets[map];
    if (!spec) {
        return false;
    }
    if (eim.getProperty(spec[0]) !== "true") {
        pi.sendNotice("The portal is sealed. Speak to Cloto to clear this stage first!");
        return false;
    }
    pi.warp(spec[1], 1);
    return true;
}
