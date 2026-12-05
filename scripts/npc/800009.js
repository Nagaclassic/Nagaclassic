// Credits: NagasakiGG
// Scrooge, storage keeper: Free Market Entrance.
function start() {
    cm.getPlayer().getStorage().sendStorage(cm.getNpc());
    cm.dispose();
}
