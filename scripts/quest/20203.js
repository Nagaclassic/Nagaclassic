// Credits: NagasakiGG
// Proof of Qualification (Bowman, Quest.wz 20203, endscript q20203e): the Bowman Job Instructor (227) gives The Proof of a Hero,
// and the Bowman Instructor (221) takes it for the 2nd job advancement. Course after MoopleDEV's Bowman instructor.
var PROOF = 4031022;
var jobs = [
    { id: 310, name: "Hunter", text: "Hunters use bows. They shoot quickly, and Arrow Bomb hits several enemies at once." },
    { id: 320, name: "Crossbowman", text: "Crossbowmen use crossbows. Each shot is heavy, and Iron Arrow goes through several enemies in a row." }
];
var status = -1, job = null;

function end(mode, type, selection) {
    if (Number(mode) !== 1) { qm.dispose(); return; }
    status++;
    if (status === 0) {
        if (qm.haveItem(PROOF, 1)) qm.sendNext("You came back safely. I knew you would pass the test easily. I'll make you much stronger now. Before that, you need to choose one of two paths. It will not be an easy decision, so if you have any questions, feel free to ask.");
        else qm.sendOk("Where is #b#t" + PROOF + "##k? I need it to see that you have passed the test.");
    } else if (status === 1) choose();
    else if (status === 2) {
        var choice = Number(selection);
        if (choice < jobs.length) { status = 0; qm.sendNext(jobs[choice].text); return; }
        job = jobs[choice - jobs.length];
        qm.sendYesNo("So you want to make the 2nd job advancement as the #b" + job.name + "#k? Once you make the decision, you won't be able to make a job advancement with any other job. Are you sure about this?");
    } else if (status === 3 && job && qm.haveItem(PROOF, 1)) {
        if (!qm.changeJobById(job.id)) { qm.sendOk("You cannot make this job advancement right now."); return; }
        if (qm.completeQuest()) qm.exchange([[PROOF, -qm.getPlayer().getItemQuantity(PROOF)]]);
        qm.sendNext("Alright! You have now become the #b" + job.name + "#k! I have also given you a little bit of #bSP#k. Open the #bSkill Menu#k to boost up the newly acquired 2nd level skills. Some of them are only available after you have learned other skills.");
    } else qm.dispose();
}

function choose() {
    var menu = "Alright, when you have made your decision, choose your occupation at the bottom.#b";
    for (var i = 0; i < jobs.length; i++) menu += "\r\n#L" + i + "#Please explain the role of the " + jobs[i].name + ".#l";
    for (i = 0; i < jobs.length; i++) menu += "\r\n#L" + (jobs.length + i) + "#I want to become the " + jobs[i].name + "!#l";
    qm.sendSimple(menu);
}
