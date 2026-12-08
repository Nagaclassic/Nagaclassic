// Credits: NagasakiGG
// Arthur (Town Clerk, Henesys): String.wz/Npc.img/229 + Citizenship Contract 0x43/0x44/0x46/0x47/0x48.
var TOWN = 1;

function greeting(status, grade) {
    var name = cm.getPlayerName();
    if (status === 1) {
        if (grade >= 10) {
            return "I'm proud of you, " + name + ", the " + cm.citizenshipGradeName(grade) + " of " + cm.citizenshipTownName(TOWN) + ".";
        }
        if (grade >= 5) {
            return "I've been waiting for you to visit us again, " + name + ".";
        }
        return "Hello, " + name + ". Can I help you with anything?";
    }
    return "Welcome! This is the Henesys Town Hall. Henesys really is a wonderful place to live.";
}

function start() {
    cm.citizenshipClerkStart(TOWN, greeting(cm.getCitizenshipStatus(TOWN), cm.getCitizenshipGrade(TOWN)));
}

function action(mode, type, selection) {
    cm.citizenshipClerkAction(TOWN, mode, type, selection);
}
