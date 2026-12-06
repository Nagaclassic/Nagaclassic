// Credits: NagasakiGG
// Denma, Henesys Plastic Surgery: a Mystery Face Coupon gives a random face in the current eye colour.
var coupon = 5152000;

function start() {
    cm.sendYesNo("You here for plastic surgery? With a #b#t" + coupon + "##k I'll give you a #rrandom#k new face. Your eye colour stays the same. Shall I begin?");
}

function action(mode, type, selection) {
    if (mode !== 1) {
        cm.sendOk("Take your time. Come back when you're ready.");
        cm.dispose();
    } else if (!cm.useBeautyCoupon(coupon)) {
        cm.sendOk("Hmm... you don't seem to have a #b#t" + coupon + "##k in your Cash tab. I can't operate without it.");
        cm.dispose();
    }
}
