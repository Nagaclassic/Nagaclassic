// Credits: NagasakiGG
// Proof of Qualification (Warrior, Quest.wz 20003, endscript q20003e): the Warrior Job Instructor (514) gives The Proof of a Hero,
// and the Warrior Instructor (511) takes it for the 2nd job advancement. Course after MoopleDEV's Warrior instructor.
var PROOF = 4031018;
var jobs = [
    { id: 110, name: "Fighter", text: "Fighters use swords and axes. Rage raises the attack of the whole party." },
    { id: 120, name: "Page", text: "Pages use swords and blunt weapons. Threaten weakens the monsters around them." },
    { id: 130, name: "Spearman", text: "Spearmen use spears and polearms, which reach further. Iron Will raises the defense of the party." }
];
var status = -1, job = null;

function end(mode, type, selection) {
    if (Number(mode) !== 1) { qm.dispose(); return; }
    status++;
    if (status === 0) {
        if (qm.haveItem(PROOF, 1)) qm.sendNext("OHH...you came back safe! I knew you'd breeze through...I'll admit you are a strong, formidable Warrior...alright, I'll make you an even stronger Warrior than you already are right now... Before THAT! you need to choose one of the three paths that you'll be given.. it isn't going to be easy, so if you have any questions, feel free to ask.");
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
