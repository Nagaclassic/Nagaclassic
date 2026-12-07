// Credits: NagasakiGG
// Companion's Magic Box (2430000) - KPQ clear reward chest
var BOX = 2430000;
var REWARDS = [
    [2000002, 15], // White Potion x15
    [2000003, 15], // Blue Potion x15
    [2000006, 10], // Mana Elixir x10
    [2020007, 5],  // Dead Mine Water x5
    [2020008, 5],  // Meltwater / Reindeer Milk x5
    [2040001, 1],  // Scroll for Helmet for DEF 60%
    [2040301, 1],  // Scroll for Earring for INT 60%
    [2040501, 1],  // Scroll for Overall Armor for DEX 60%
    [2040704, 1],  // Scroll for Shoes for Jump 60%
    [2040804, 1],  // Scroll for Gloves for ATT 60%
    [2043001, 1],  // Scroll for One-Handed Sword for ATT 60%
    [2044001, 1],  // Scroll for Two-Handed Sword for ATT 60%
    [2044501, 1],  // Scroll for Bow for ATT 60%
    [2044701, 1],  // Scroll for Claw for ATT 60%
    [1032002, 1],  // Blue Moon / Red Cross Earrings
    [1072128, 1],  // Squishy Shoes
    [4010000, 3],  // Bronze Ore x3
    [4010001, 3],  // Steel Ore x3
    [4010002, 3],  // Mithril Ore x3
    [4010003, 3],  // Adamantium Ore x3
    [4010004, 3],  // Silver Ore x3
    [4010005, 3],  // Orihalcon Ore x3
    [4010006, 3],  // Gold Ore x3
    [4020000, 3],  // Garnet Ore x3
    [4020001, 3],  // Amethyst Ore x3
    [4020002, 3],  // Aquamarine Ore x3
    [4020003, 3],  // Emerald Ore x3
    [4020004, 3],  // Opal Ore x3
    [4020005, 3],  // Sapphire Ore x3
    [4020006, 3],  // Topaz Ore x3
    [4020007, 3]   // Diamond Ore x3
];

function start() {
    if (!cm.haveItem(BOX, 1)) {
        cm.dispose();
        return;
    }
    var prize = REWARDS[Math.floor(Math.random() * REWARDS.length)];
    if (!cm.canHold(prize[0], prize[1])) {
        cm.sendOk("Make room in your inventory before opening the #t" + BOX + "#!");
        cm.dispose();
        return;
    }
    cm.gainItem(BOX, -1);
    cm.gainItem(prize[0], prize[1]);
    cm.sendOk("You opened #b#t" + BOX + "##k and received #b" + prize[1] + "x #t" + prize[0] + "##k!");
    cm.dispose();
}
