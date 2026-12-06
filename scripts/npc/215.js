// Credits: NagasakiGG
// Natalie, Henesys Hair Salon: a Mystery Hair Coupon gives a random hairstyle in the current hair colour.
var coupon = 5150000;

function start() {
    cm.sendYesNo("I'm Natalie, the owner of this salon. With a #b#t" + coupon + "##k I'll give you a brand-new, #rrandom#k hairstyle. Your hair colour stays the same. Shall we begin?");
}

function action(mode, type, selection) {
    if (mode !== 1) {
        cm.sendOk("Come back whenever you feel like a new look.");
        cm.dispose();
    } else if (!cm.useBeautyCoupon(coupon)) {
        cm.sendOk("Hmm... it looks like you don't have a #b#t" + coupon + "##k in your Cash tab. Sorry, I can't style your hair without it.");
        cm.dispose();
    }
}
