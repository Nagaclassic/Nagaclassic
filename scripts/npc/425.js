// Credits: NagasakiGG
// Roxy (City Clerk, Kerning City): String.wz/Npc.img/425 + Citizenship Contract 0x43/0x44/0x46/0x47/0x48.
var TOWN = 2;

function greeting(status, grade) {
    var name = cm.getPlayerName();
    if (status === 1) {
        if (grade >= 10) {
            return "You are absolutely indispensable to this city, " + name + ". Becoming a " + cm.citizenshipGradeName(grade) + " is truly a great honor.";
        }
        if (grade >= 5) {
            return "Have you gotten used to city life yet?";
        }
        return "Ah, you're here, " + name + "! I have high expectations for you.";
    }
    if (status === 2) {
        return "This is the Kerning City Community Center. We handle things here. This town has its own unique charm... for better or worse.";
    }
    return "This is the Kerning City Community Center. We handle things here. If you're thinking of settling down here, you've come to the right place.";
}

function start() {
    cm.citizenshipClerkStart(TOWN, greeting(cm.getCitizenshipStatus(TOWN), cm.getCitizenshipGrade(TOWN)));
}

function action(mode, type, selection) {
    cm.citizenshipClerkAction(TOWN, mode, type, selection);
}
