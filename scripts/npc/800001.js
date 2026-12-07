// Credits: NagasakiGG
// Cloto - Kerning City Party Quest Stages 1..5 judge
var COUPON = 4001001;
var PASS = 4001002;
var BOX = 2430000;

// Exact Map8/080000100..080000300 coordinates from Map.wz
var STAGE2_ROPES = [
    [-745, -360, -690, -170], // lr[4]
    [-610, -350, -555, -155], // lr[5]
    [-510, -150, -450, 105],  // lr[6]
    [-780, -155, -725, 105]   // lr[7]
];

var STAGE3_PLATFORMS = [
    [777, -125, 933, -70],    // platform 1 (fh[1/2])
    [597, -185, 753, -130],   // platform 2 (fh[1/4])
    [957, -185, 1113, -130],  // platform 3 (fh[1/5])
    [687, -245, 843, -190],   // platform 4 (fh[1/6])
    [867, -245, 1023, -190]   // platform 5 (fh[1/7])
];

var STAGE4_BARRELS = [
    [900, -245, 957, -220],   // barrel 1 (obj_guide/0)
    [866, -195, 923, -170],   // barrel 2 (obj_guide/1)
    [935, -195, 992, -170],   // barrel 3 (obj_guide/2)
    [833, -145, 890, -115],   // barrel 4 (obj_guide/3)
    [900, -145, 957, -115],   // barrel 5 (obj_guide/4)
    [968, -145, 1025, -115]   // barrel 6 (obj_guide/5)
];

function requiredCouponsForJob(jobId) {
    if (jobId >= 200 && jobId < 300) {
        return 20;
    }
    if (jobId === 0) {
        return 10;
    }
    return 25;
}

function checkComboStage(eim, mapId, boxes, clearKey, comboKey, nextStage, expReward, stageLabel) {
    if (!cm.isLeader()) {
        cm.sendOk("Only the party leader may talk to me to check your positions.");
        cm.dispose();
        return;
    }
    if (eim.getProperty(clearKey) === "true") {
        cm.sendOk("You have already cleared this stage. Proceed through the portal!");
        cm.dispose();
        return;
    }
    var targetParts = eim.getProperty(comboKey).split(",");
    var targets = {};
    for (var i = 0; i < targetParts.length; i++) {
        targets[parseInt(targetParts[i], 10)] = true;
    }
    var totalPlayers = 0;
    var correct = 0;
    for (var j = 0; j < boxes.length; j++) {
        var b = boxes[j];
        var cnt = eim.countPlayersInArea(mapId, b[0], b[1], b[2], b[3]);
        totalPlayers += cnt;
        if (cnt > 0 && targets[j]) {
            correct++;
        }
    }
    if (totalPlayers !== 3) {
        cm.sendOk("Exactly 3 party members must be positioned on different " + stageLabel + ". Currently " + totalPlayers + " are in place.");
        cm.dispose();
        return;
    }
    if (correct === 3) {
        eim.setProperty(clearKey, "true");
        eim.setProperty("stage", nextStage);
        eim.givePartyExp(expReward);
        eim.broadcastMessage("Stage cleared! Everyone gained " + expReward + " EXP. Enter the portal to continue!");
        cm.sendOk("Correct! That was the exact combination. You may advance to the next stage!");
    } else {
        eim.broadcastMessage("Stage attempt: " + correct + " out of 3 positions are correct.");
        cm.sendOk("Incorrect combination (" + correct + " out of 3 correct). Try rearranging your party!");
    }
    cm.dispose();
}

function handleStage1(eim) {
    if (cm.isLeader()) {
        if (eim.getProperty("stage1clear") === "true") {
            cm.sendOk("Stage 1 is already cleared. Proceed through the portal!");
            cm.dispose();
            return;
        }
        var neededPasses = Math.max(1, cm.getPartySize() - 1);
        if (!cm.haveItem(PASS, neededPasses)) {
            cm.sendOk("Wait until your " + neededPasses + " party members complete their coupon tasks, collect all #b" + neededPasses + " Passes#k (#t" + PASS + "#), and talk to me again.");
            cm.dispose();
            return;
        }
        cm.gainItem(PASS, -neededPasses);
        eim.setProperty("stage1clear", "true");
        eim.setProperty("stage", "2");
        eim.givePartyExp(100);
        eim.broadcastMessage("Stage 1 cleared! Everyone gained 100 EXP. Head through the portal!");
        cm.sendOk("Well done collecting all the Passes! The portal to Stage 2 is now open.");
        cm.dispose();
        return;
    }
    var memberDoneKey = "s1_done_" + cm.getPlayerName();
    if (eim.getProperty(memberDoneKey) === "true") {
        cm.sendOk("You already received your Pass! Drop it for your party leader so they can bring them to me.");
        cm.dispose();
        return;
    }
    var needKey = "s1_need_" + cm.getPlayerName();
    var needStr = eim.getProperty(needKey);
    if (!needStr) {
        var needed = requiredCouponsForJob(cm.getJob());
        eim.setProperty(needKey, String(needed));
        cm.sendOk("Your challenge is to hunt Ligators and bring me #b" + needed + " Coupons#k (#t" + COUPON + "#).");
        cm.dispose();
        return;
    }
    var req = parseInt(needStr, 10);
    if (!cm.haveItem(COUPON, req)) {
        cm.sendOk("You still need #b" + req + " Coupons#k (#t" + COUPON + "#). Hunt the Ligators on this map!");
        cm.dispose();
        return;
    }
    if (!cm.canHold(PASS, 1)) {
        cm.sendOk("Make sure you have at least 1 free ETC slot first.");
        cm.dispose();
        return;
    }
    cm.gainItem(COUPON, -req);
    cm.gainItem(PASS, 1);
    eim.setProperty(memberDoneKey, "true");
    cm.sendOk("Great job! Here is your Pass (#t" + PASS + "#). Give it to your party leader!");
    cm.dispose();
}

function handleStage5(eim) {
    if (!cm.isLeader()) {
        cm.sendOk("Have your party leader defeat King Slime and bring me #b10 Passes#k (#t" + PASS + "#).");
        cm.dispose();
        return;
    }
    if (eim.getProperty("stage5clear") === "true") {
        cm.sendOk("You have already defeated King Slime and cleared the quest!");
        cm.dispose();
        return;
    }
    if (!cm.haveItem(PASS, 10)) {
        cm.sendOk("Bring me #b10 Passes#k (#t" + PASS + "#) from King Slime and the monsters below!");
        cm.dispose();
        return;
    }
    cm.gainItem(PASS, -10);
    eim.setProperty("stage5clear", "true");
    eim.givePartyExp(1500);
    eim.givePartyItems(BOX, 1);
    eim.broadcastMessage("Congratulations! First Accompaniment cleared! Everyone earned 1,500 EXP and a Companion's Magic Box!");
    eim.warpParty(80000500, 1);
    cm.eventAction("start_bonus");
    cm.dispose();
}

function start() {
    var eim = cm.getEventInstance();
    if (eim == null) {
        cm.sendOk("You don't appear to be inside an active Party Quest instance.");
        cm.dispose();
        return;
    }
    var map = cm.getMapId();
    if (map === 80000000) {
        handleStage1(eim);
    } else if (map === 80000100) {
        checkComboStage(eim, 80000100, STAGE2_ROPES, "stage2clear", "stage2_combo", "3", 200, "ropes");
    } else if (map === 80000200) {
        checkComboStage(eim, 80000200, STAGE3_PLATFORMS, "stage3clear", "stage3_combo", "4", 400, "cat platforms");
    } else if (map === 80000300) {
        checkComboStage(eim, 80000300, STAGE4_BARRELS, "stage4clear", "stage4_combo", "5", 800, "numbered barrels");
    } else if (map === 80000400) {
        handleStage5(eim);
    } else {
        cm.sendOk("Good luck with the rest of your adventure!");
        cm.dispose();
    }
}
