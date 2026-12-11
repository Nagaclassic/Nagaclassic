// Credits: NagasakiGG
var page;

function start() {
    if (!cm.canManage()) {
        cm.sendOk("This menu requires GM privileges.");
        return;
    }
    page = "menu";
    cm.sendSimple(cm.getNpcName() + "\r\n#b#L0#Set level#l\r\n#L1#Level up once#l\r\n"
        + "#L2#Set job#l\r\n#L4#Grant local NX#l\r\n"
        + "#L5#Show character state#l\r\n#L6#Reset EXP#l\r\n#L7#Go to starting map#l\r\n#L8#GM commands#l\r\n"
        + "#L9#Get test items#l\r\n#L10#Get 1,000,000 meso#l\r\n#L11#Set crafting level (all professions)#l\r\n"
        + "#L12#Warp to a test map#l\r\n#L13#Reload Monsterdrops#l\r\n#L14#GM Maps#l\r\n#L15#Testing#l#k");
}

// Test maps: map ID and name.
var testMaps = [[10004000, "Perion (Silas Irons, crafting table)"], [10001007, "Henesys Town Hall (town clerk)"],
    [10001000, "Henesys"], [900000000, "The Manager's Room"]];

// Special and event maps: group, then map ID and name (String.wz).
var gmMaps = [
    ["Special rooms", [[900000000, "The Manager's Room"], [99999999, "White Room"], [89000000, "Truth Booth"]]],
    ["Event: Maple Hill, exit and reward", [[90000000, "Maple Hill"], [90050000, "Leaving the Event"],
        [90050001, "Receiving the Reward For the Event"]]],
    ["Event: Physical Fitness Test", [[90040000, "Waiting Room"], [90040001, "Level 1"], [90040002, "Level 2"],
        [90040003, "Level 3"], [90040004, "Level 4"], [90040010, "Easy Waiting Room"], [90040011, "Easy Level 1"],
        [90040012, "Easy Level 2"], [90040013, "Easy Level 3"], [90040020, "Normal Waiting Room"],
        [90040021, "Normal Level 1"], [90040022, "Normal Level 2"], [90040023, "Normal Level 3"]]],
    ["Event: Up and Up", [[90040101, "Level 1"], [90040102, "Level 2"], [90040103, "Level 3"]]],
    ["Event: Coconut Harvest", [[90040200, "Coconut Harvest"], [90040201, "Coconut Harvest"],
        [90040202, "Coconut Harvest"], [90040203, "G* Coconut Season"]]]
];
var group;

// Testing: what the open in-game tests need (guild, Cash Shop crates, Happyville, source cleanup). Item IDs from the Classic WZ.
var CRATES = [5222000, 5222001, 5222002, 5222003, 5222100, 5222200]; // Item.wz/Cash/0522.img, the six CashCrateFactory pools
var CRATE_DAYS = 7; // Etc.wz/Commodity.img Period of the crates sold in the Cash Shop
var testing = [
    ["Guild: level 25 and 50,000,000 meso (found, emblems, tag, expand to 200)", function () {
        if (cm.getLevel() < 25) cm.setLevel(25);
        return giveMeso(50000000);
    }],
    ["Cash Shop crates: 2 x 5 Mystery Fashion Crates and 1 of each other crate", function () {
        var items = [[CRATES[0], 5, CRATE_DAYS], [CRATES[0], 5, CRATE_DAYS]];
        for (var i = 1; i < CRATES.length; i++) items.push([CRATES[i], 1, CRATE_DAYS]);
        return cm.exchange(items) ? "The crates are in your Cash tab." : "Your Cash tab is full; nothing was given.";
    }],
    ["Cash Shop crates: 100,000 local NX (buy crates for the locker test)", function () {
        var room = 2147483647 - cm.getNx();
        if (room === 0) return "Your local NX balance is at its maximum.";
        return "Local NX balance: " + cm.grantNx(Math.min(room, 100000)) + ".";
    }],
    ["Happyville: level 10 and the quest items (Pet Food, Rudolph, antlers, snowballs, gift boxes)", function () {
        if (cm.getLevel() < 10) cm.setLevel(10);
        // 500020 Pet Food x10, 500021 Tamed Rudolph, 500022 Torr's Antlers, 500023 Delicious Snowball x30, 500026 Red-Nose Gift Box x5.
        return cm.exchange([[2120000, 10], [4031251, 1], [4031252, 1], [4031253, 30], [4031256, 5]])
            ? "Happyville quest items given." : "Your inventory is full; nothing was given.";
    }],
    ["Source cleanup: Return Scrolls, potions, kits and crafting materials", function () {
        if (!cm.exchange([[2030000, 10]])) return "Your Use tab is full; nothing was given.";
        return "10 Return Scrolls given.\r\n" + cm.giveTestItems(0) + "\r\n" + cm.giveTestItems(1);
    }],
    ["Warp: Guild Headquarters (Mariel, Inky)", 10000004],
    ["Warp: Ellinia (Rooney, Happyville entry)", 10002000],
    ["Warp: Happyville", 91000000]
];

function giveMeso(amount) {
    var room = 2147483647 - cm.getMeso();
    if (room <= 0) return "Your meso is at its maximum.";
    return "Meso: " + cm.gainMeso(Math.min(room, amount));
}

function commands() {
    page = "commands";
    cm.sendSimple(cm.getCommandsMenu());
}

function action(mode, type, selection) {
    if (mode !== 1 || type === 1) {
        cm.dispose();
        return;
    }
    if (page === "commands") {
        cm.sendOk(cm.getCommandHelp(selection));
        return;
    }
    if (page === "job") cm.setJob(selection);
    else if (page === "level") cm.setLevel(selection);
    else if (page === "nx") cm.sendOk("Local NX balance: " + cm.grantNx(selection) + ". Open the Cash Shop to see it.");
    else if (page === "items") cm.sendOk(cm.giveTestItems(selection));
    else if (page === "crafting") {
        cm.setCraftingLevel(selection);
        cm.sendOk("All six professions are now at crafting level " + selection + ".");
    }
    else if (page === "warp") cm.warp(testMaps[selection][0]);
    else if (page === "gmgroups") {
        page = "gmmaps";
        group = gmMaps[selection];
        var maps = group[0] + "\r\n#b";
        for (var i = 0; i < group[1].length; i++) maps += "#L" + i + "#" + group[1][i][0] + " - " + group[1][i][1] + "#l\r\n";
        cm.sendSimple(maps + "#k");
    }
    else if (page === "gmmaps") cm.warp(group[1][selection][0]);
    else if (page === "testing") {
        var entry = testing[selection];
        if (typeof entry[1] === "number") cm.warp(entry[1]);
        else cm.sendOk(entry[1]());
    }
    else if (page === "menu") choose(selection);
}

function choose(selection) {
    switch (selection) {
        case 0:
            page = "level";
            cm.sendGetNumber("Enter a level from 1 to 200.", cm.getLevel(), 1, 200);
            break;
        case 1:
            if (cm.getLevel() === 200) cm.sendOk("Your character is already level 200.");
            else cm.setLevel(cm.getLevel() + 1);
            break;
        case 2:
            page = "job";
            cm.sendSimple("Choose a job.\r\n#b" + cm.getJobChoices() + "#k");
            break;
        case 4:
            var room = 2147483647 - cm.getNx();
            if (room === 0) cm.sendOk("Your local NX balance is at its maximum.");
            else {
                page = "nx";
                cm.sendGetNumber("Enter the amount of local NX to add.", 1, 1, room);
            }
            break;
        case 5:
            cm.sendOk("Character ID: " + cm.getPlayerId() + "\r\nLevel: " + cm.getLevel()
                + "\r\nJob ID: " + cm.getJob() + "\r\nMap ID: " + cm.getMapId()
                + "\r\nChannel: " + cm.getChannel() + "\r\nAvailable AP: " + cm.getAbilityPoints()
                + "\r\nAvailable SP (Beginner / 1st / 2nd / 3rd): " + cm.getSkillPoints(0) + " / "
                + cm.getSkillPoints(1) + " / " + cm.getSkillPoints(2) + " / " + cm.getSkillPoints(3)
                + "\r\nLocal NX: " + cm.getNx());
            break;
        case 6: cm.resetExp(); break;
        case 7: cm.warpToStart(); break;
        case 8: commands(); break;
        case 9:
            page = "items";
            cm.sendSimple(cm.getTestItemMenu());
            break;
        case 10:
            var meso = cm.gainMeso(1000000);
            cm.sendOk(meso < 0 ? "That would exceed the meso limit." : "Meso: " + meso);
            break;
        case 11:
            page = "crafting";
            cm.sendGetNumber("Enter a crafting level from 0 (not learned) to 9.", 2, 0, 9);
            break;
        case 12:
            page = "warp";
            var text = "Where to?\r\n#b";
            for (var i = 0; i < testMaps.length; i++) text += "#L" + i + "#" + testMaps[i][0] + " - " + testMaps[i][1] + "#l\r\n";
            cm.sendSimple(text + "#k");
            break;
        case 13:
            cm.reloadDrops();
            cm.sendOk("Monster drops reloaded. Every monster killed from now on uses the current drop_data.");
            break;
        case 14:
            page = "gmgroups";
            var groups = "GM Maps\r\n#b";
            for (var j = 0; j < gmMaps.length; j++) groups += "#L" + j + "#" + gmMaps[j][0] + "#l\r\n";
            cm.sendSimple(groups + "#k");
            break;
        case 15:
            page = "testing";
            var tests = "What do you want to test?\r\n#b";
            for (var t = 0; t < testing.length; t++) tests += "#L" + t + "#" + testing[t][0] + "#l\r\n";
            cm.sendSimple(tests + "#k");
            break;
    }
}
