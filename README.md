# NagaClassic

Java server for MapleStory Classic World. The source layout, database access, and
script organization follow [MoopleEurope-v70](https://github.com/esansonetti311/MoopleEurope-v70/tree/v70)
(branch `v70`, commit `8108b74103c031798fccad7c600de0f86e67cb89`).
The opcodes and packet layouts are implemented for the Classic x64 client.
A v70 client is not supported. Credits: **NagasakiGG**.

## Prerequisites

Install the prerequisites outside this project:

- **JDK 8 with Nashorn**, including `java`, `javac`, and `jar`; `JAVA_HOME`
  must point to this JDK. Newer JDKs do not replace the Nashorn API used here.
- **Apache Ant 1.10**, with its `bin` directory in `PATH`.
- **A running MySQL 8.4 service** with TLS at `127.0.0.1:3307`, and the
  `mysql` command-line client in `PATH`. Install and manage the service through
  the operating system or your own MySQL installation.
- **Connector/J** at `lib/mysql-connector-j-8.4.0.jar`.
- Matching **Classic WZ data** and, for gameplay testing, the matching client.

The project does not install or start Java or MySQL runtimes. The build creates
`dist/nagaclassic.jar` and copies the JDBC driver to `dist/lib`.

## Database and private credentials

The server uses the **`nagaclassic_mscw`** database. Start the MySQL service first
and provide a dedicated application user with permissions on this database.
The public example uses the username `mscwp`.
The project does not create or modify MySQL users or passwords.

For a new installation, a MySQL administrator can run the following example
statements in an existing administration session. Replace the password
placeholder; do not recreate users that already exist:

```sql
CREATE DATABASE IF NOT EXISTS nagaclassic_mscw CHARACTER SET utf8mb4;
CREATE USER 'mscwp'@'127.0.0.1' IDENTIFIED BY 'REPLACE_WITH_PRIVATE_PASSWORD';
GRANT SELECT, INSERT, UPDATE, DELETE ON nagaclassic_mscw.* TO 'mscwp'@'127.0.0.1';
```

Choose a private directory outside the project. The launchers look for it through
`MSCWP_SECRET_CONFIG_DIR`, then through the single absolute path line in
`config/secret-directory.local.txt`, and finally in the project's `config` directory.
For an existing installation, keep using its existing private directory.

Create **both** files in that directory before running setup:

`database.properties` for normal server access:

```properties
jdbc.url=jdbc:mysql://127.0.0.1:3307/nagaclassic_mscw?sslMode=REQUIRED&allowPublicKeyRetrieval=false&connectionTimeZone=UTC
jdbc.user=mscwp
jdbc.password=REPLACE_WITH_PRIVATE_PASSWORD
```

`mysql-admin.cnf` for importing the schema with an existing administrator:

```ini
[client]
user=REPLACE_WITH_EXISTING_ADMIN_USER
password=REPLACE_WITH_PRIVATE_ADMIN_PASSWORD
host=127.0.0.1
port=3307
protocol=TCP
ssl-mode=REQUIRED
```

Restrict access to these files to your own user; on Linux, for example, use
permissions `700` for the directory and `600` for the files.
`config/database.properties.example` provides a template.

The root `server.properties` file selects the active database through `db_url`
and `db_user`. Leave `db_pass` empty to read the password from the private file.
Private `jdbc.url` and `jdbc.user` values are fallbacks when the public values
are empty. If you use a different application user, update both configurations
accordingly. Credentials are not included in the JAR.

## Windows setup and startup

In **cmd.exe**, adjust the paths to match your installation:

```bat
set "JAVA_HOME=C:\Tools\jdk8"
set "PATH=%JAVA_HOME%\bin;C:\Tools\ant\bin;C:\Tools\mysql\bin;%PATH%"
set "MSCWP_SECRET_CONFIG_DIR=%LOCALAPPDATA%\NagaClassic\config"
cd /d C:\Path\To\NagaClassic
build_server.bat
create_server.bat
setup_database.bat
run_server.bat db-check
run_server.bat create-account MyAccount
launch_server.bat
```

Before running `setup_database.bat`, configure MySQL, the application user, and
both private files. **Run setup only against an empty target installation.**
For an existing database, skip this step and run `db-check` directly.

The combined launcher starts Login and Channel in one JVM and stays in the
foreground. **Ctrl+C** stops both listeners. Manage MySQL independently through
your service manager. To use separate processes, run `run_server.bat login`
and `run_server.bat channel`; do not run these alongside the combined launcher
on the same ports.

## Linux setup and startup

Install JDK 8, Ant, and MySQL separately, start the MySQL service with TLS at
`127.0.0.1:3307`, and configure the users and files described above.
From the project directory:

```sh
export JAVA_HOME=/path/to/jdk8
export PATH="$JAVA_HOME/bin:$PATH"
export MSCWP_SECRET_CONFIG_DIR="$HOME/.config/nagaclassic"
mkdir -p "$MSCWP_SECRET_CONFIG_DIR"
chmod 700 "$MSCWP_SECRET_CONFIG_DIR"
# Create database.properties and mysql-admin.cnf here as described above.
sh build.sh
sh create_server_linux.sh
sh setup_database.sh
sh run_server_linux.sh db-check
sh run_server_linux.sh create-account MyAccount
sh launch_server.sh
```

Ant and `mysql` must also be available in `PATH`. Skip setup for an existing
database. Shell syntax and the shared Java paths have been checked; a complete
native Linux gameplay test is still pending.

## WZ import and configuration

`create_server` prompts for the Classic client, `appdata`, or `Data` directory.
To supply the WZ path without a prompt, use
`create_server.bat --wz-dir "E:\Games\Classic\Data"` or
`sh create_server_linux.sh --wz-dir "/path/to/Classic/Data"`.
A single `.wz` file does not provide all required server data.

The Java importer validates and processes the data first. Only after a successful
and the platform launcher. Existing configurations and original WZ files are
preserved. Previous exports are backed up when replaced; failed imports are not
published as complete data. Graphics and audio are recorded as the required
metadata, while separate `.ms` packages are reported as not imported.
Python and a separate XML exporter are not required.

The default destination is `data/classic-xml`. `--data-dir` selects another import
destination; `--output-dir` selects another setup root directory. That directory
also needs `dist`, `tools`, `config`, and `scripts` to start the server.
The import destination must be outside the client data tree. Options that
conflict with existing settings are rejected.

Shared settings are stored in **`server.properties`**:

| Setting | Meaning / default |
| --- | --- |
| `host`, `loginport`, `channelport` | `127.0.0.1`, `8484`, `8485` |
| `login.max.connections`, `channel.max.connections` | Concurrent connections: `16`, `5` |
| `login.socket.timeout.ms`, `channel.socket.timeout.ms` | Socket timeout: `600000` ms each |
| `login.max.packet.bytes`, `channel.max.packet.bytes` | Maximum frame size: `65536`, `1048576` bytes |
| `version`, `locale` | Classic handshake: `100`, `1` |
| `wzpath` | Imported server data: `data/classic-xml` |
| `worlds`, `worldname0`, `channels0` | One world named `Local`, five virtual channels |
| `flag0`, `servermessage0`, `eventmessage0` | World selection display |
| `exprate0` | Monster and supported quest EXP multiplier, default `1` |
| `java.heap.mb` | Java heap in MiB, default `1024` |
| `character.start.map`, `character.start.portal` | Starting position for new characters |
| `gm.character.start.map`, `gm.character.start.portal` | Starting position for new GM characters: `900000000`, `0` |
| `gm.character.job` | Job for new GM characters: `800` |
| `gm.character.equipment` | Initial GM equipment as comma-separated `slot:item` pairs |
| `quest.1002.initialHp` | Current HP persisted when accepting Roger's quest |
| `monster.respawn.interval.ms` | Fallback respawn interval of `10000` when WZ data supplies no value |

The five virtual channels share the Channel listener. One world, one to five
channels, and the local host are supported. Other worlds or hosts, GM-only mode,
and drop or meso rates other than one are rejected. Changing the version and
locale alone does not implement a different client protocol.

Settings are loaded at startup. Java accepts `-Dserver.properties=/absolute/path`
and `-Dwzpath=/absolute/path`. As in MoopleEurope, `create_server` runs `net.server.CreateSettings` with
`CLASSPATH=.;dist\*;lib\*` and generates `launch_server`, which starts
`java -cp dist\*;lib\* -Xmx<heap>m -Dwzpath=<wzpath> net.server.Server` with the heap and
wzpath fixed at generation; run `create_server` again after changing them. Arguments
are passed through: `launch_server.bat` starts both services, while
`launch_server.bat login` or `launch_server.bat channel` starts one service.
`server login` and `server channel` also work; profile file paths are no longer accepted.

`server.properties` is the shared operator configuration, including world settings,
ports and role-specific listener limits (`login.max.connections`, `channel.max.connections`,
`login.socket.timeout.ms`, `channel.socket.timeout.ms`, `login.max.packet.bytes`,
`channel.max.packet.bytes`). The packet limit applies to one frame, not a whole connection.
`config/server.properties.example` supplies public defaults to the build and setup wizard.
The private database credentials overlay remains separate.

Internal login/channel protocol settings and debug switches are compiled into
`src/constants/DebuggOptions.java`. `PACKET_CAPTURE` (default `false`) controls packet
files for both services; `LOGIN_PACKET_DEBUG` and `CHANNEL_PACKET_DEBUG` control console
packet diagnostics. Captures can contain credentials. Rebuild and restart after changing
Java options. `packet.capture` and Classic header overrides in `server.properties` are
no longer used. There are no `login.properties`, `channel.properties` or `world.properties`
configuration files to maintain.

`src/constants/ExpTable.java` follows MoopleDEV's level-indexed array and
`getExpNeededForLevel(int)` API. The array is generated once from four formulas:
levels 1..5 use `(floor(level^2 / 2) + 15) * level`; levels 6..50 use
`q = floor(level^2 / 3)`, then `(q + 19) * q`; levels 51..89 use
`trunc(previous EXP * 1.0548)`; levels 90..99 use `trunc(previous EXP * 2.1)`.
Integer arithmetic applies truncation at each level without floating-point rounding.
It retains all Classic World EXP requirements for levels 1..99, using `long`
because levels 97..99 exceed the signed `int` range.
Natural EXP progression stops at level 100. No `experience.properties` file is needed.

## Source layout and JavaScript

`src/client` contains account, character, and inventory state; `constants` contains
settings; `net` contains opcodes and handlers; `provider` handles WZ/XML access;
`scripting` contains script managers; `server` contains maps and gameplay rules;
and `tools` contains shared packet and database utilities. `net.server.Server`
is the server entry point, and `net.server.CreateSettings` generates configuration.

WZ data is read as in MoopleDEV: `MapleDataProviderFactory` (one cached provider per archive under
`-Dwzpath`) returns `MapleData` trees from the importer's XML, read through `MapleDataTool`. The
factories hold the data: `server.MapleItemInformationProvider` (items, pets, equipment, appearance
assets), `client.SkillFactory`, `server.life.MapleLifeFactory` (monsters, NPC names),
`server.maps.MapleMapFactory` (maps via `ClassicMaps`), `server.quest.MapleQuest` and
`server.CashItemFactory`. Provider tests use `test/fixtures/wz`, never `data/`.

Opcode numbers are stored in `config/opcodes/client-20261118/recv.properties` and `send.properties`.
Java uses enum names; the receive names follow MoopleEurope-v70 (`PLAYER_LOGGEDIN`,
`CHARLIST_REQUEST`, `MOVE_LIFE`, ...).

Incoming packets are dispatched as in MoopleDEV: `net.server.Server` decodes a frame and
passes it to `MapleServerHandler.messageReceived`, which looks up the handler in
`PacketProcessor.getProcessor(world, channel)` (channel `-1` = login server), checks
`validateState` and calls `handlePacket(SeekableLittleEndianAccessor slea, MapleClient c)`.
Each opcode has its own stateless class extending `AbstractMaplePacketHandler`:
`net.server.handlers.login` (e.g. `LoginPasswordHandler`, `CharlistRequestHandler`,
`CreateCharHandler`), `net.server.channel.handlers` (e.g. `PlayerLoggedinHandler`,
`ChangeMapHandler`, `NPCTalkHandler`, `CloseRangeDamageHandler`, `CashOperationHandler`)
and `net.server.handlers` (`KeepAliveHandler`, `ChangeLanguageHandler`).
`client.MapleClient` holds the account and login state. A new handler is one class plus one
`registerHandler` line in `PacketProcessor.reset`.

The object model follows MoopleDEV: `client.MapleCharacter` (loaded with `loadCharFromDB`,
reached through `MapleClient.getPlayer()`), the inventories in `client.inventory`
(`MapleInventoryType`, `Item`, `Equip`, `MapleInventory`, loaded by `ItemFactory`),
`server.MapleInventoryManipulator`, `server.maps` (`MapleMap`, `MapleMapFactory`, `MaplePortal`),
`net.server.channel.Channel` (`getMapFactory`) and `net.server.world.World` (`getPlayerStorage`).
Unlike MoopleDEV, every change is committed by the stores (`CharacterStore`,
`GameRuntimeStore`, `InventoryStore`, `CashShopStore`, ...) in its own transaction when it
happens; `MapleCharacter` holds the latest committed record and `saveToDB()` only confirms it.
`net.server.channel.ClassicGameSession` is the character's presence on the channel server (field,
channel, Cash Shop, leaving) and the connection's lock; requests are handled in
`net.server.channel.handlers`, dialogues in `scripting`, GM chat commands in `client.command.Commands`.
Handlers read their fields in order from `slea`, as in MoopleDEV. Reading past the end rejects the request.
Outgoing packets are built in `tools.packets`, one class per area (`LoginPackets`,
`FieldPackets`, `FieldEntryPackets`, `NpcPackets`, `StatPackets`, `InventoryPackets`,
`CashShopPackets`, `MobPackets`, `SocialPackets`, `PetPackets`, `BeautyAlbumPackets`),
similar to MoopleDEV's `MaplePacketCreator`. `PacketWriter` also offers MoopleDEV
writer names (`writeByte`, `writeShort`, `writeInt`, `writeLong`,
`writeMapleAsciiString`, `write`, `skip`); strings stay UTF-8.

`ant test` compares every deterministic packet builder with the bytes in
`test/golden/packets-client-20261118.golden` for the client shipped with this handoff.
A refactor must keep these bytes identical. Re-record only for an intended wire change:
`ant test -Dgolden.record=true`. The older `packets.golden` is retained as a historical
fixture; its opcode set is not shipped here. The test target also checks all 99 EXP
requirements and both listeners using packaged defaults and custom operator settings
from an otherwise empty working directory.
The base SQL schema is defined in `sql/nagaclassic_mscw.sql`.
`setup_database` imports it only into an empty target and then checks application
access. It does not update existing tables or migrate saved characters.
Before running this build against an existing database, apply
`sql/migrations/20261205-safety-charm-revive.sql` once. It adds the durable
`characters.safetyCharmRevive` flag: consuming a Safety Charm on death and granting
the subsequent full HP/MP revive survive reconnects and transaction retries.
Fresh databases already include this column in the base schema.
The dump contains no accounts, passwords, or other records.

`sql/monsterdrop.sql` holds all monster drops. Import it after the schema with the MySQL
client; it replaces every row of `drop_data`. `setup_database` does not import it. There are no
general upgrade scripts for older databases; apply the specific migration above and
do not rerun the initial schema setup against an existing one.

| Script | Entry point |
| --- | --- |
| `scripts/npc/<NPC-ID>.js` | `start()`, `action(mode,type,selection)` with `cm` |
| `scripts/quest/<Quest-ID>.js` | `start(...)` and/or `end(...)` with `qm`, one per stage that has a `startscript`/`endscript` in Quest.wz |
| `scripts/portal/<WZ-script-name>.js` | `enter(pi)` with `pi` |
| `scripts/event/<Name>.js` | Instance callbacks with `em` / `eim` |

Nashorn receives the exposed server functions, without a JDBC connection or
network session. New interactions load the current scripts; running instances
retain their state. Dialogs use methods such as `sendOk`, `sendSimple`,
`sendAcceptDecline`, and `dispose`. `pi.warpToTarget()` uses the WZ portal target.
`cm`, `qm` and `pi` share the MoopleDEV player methods:

- `haveItem(id[, quantity])`: whether the bags hold that many; worn equipment does not count.
- `gainItem(id[, quantity][, show])` and `gainItem(id, quantity, randomStats, show)`: gives items, or takes
  them when the quantity is negative. Every call is committed at once and returns whether it happened
  (MoopleDEV returns nothing). Equipment comes one piece per call with its WZ base stats, so
  `randomStats` has no effect; cash items and pets are refused.
- `exchange([[id, count], [id, count, days], ...])`: takes (negative count) and gives several items at once, all or
  none; it also gives cash items and pets, which `days` can limit. `canExchange(...)` only asks.
- `qm.getQuestProgress()` / `qm.setQuestProgress(text)`: a value of the quest's own script, kept over a daily restart.
- `getPlayer()`: the character's getters (`getId`, `getName`, `getLevel`, `getJob` as job ID, `getStr`,
  `getHp`, `getMapId`, `isGM`, ...), `getItemQuantity(id[, checkEquipped])`, `changeMap(map[, portal])` and
  `message(text)`.

The item, map, and reactor script directories mirror the reference layout;
their gameplay hooks are not implemented yet.

A quest script only runs for a stage with a `startscript` or `endscript` in Quest.wz (QUEST_ACTION 4/5);
without the function for that stage the server shows the WZ dialogue. All other stages run in the client and
arrive as QUEST_ACTION 1/2. Script errors do not trigger an alternative reward path. `qm.startQuest()` and `qm.completeQuest()`
execute validated transactions. Event callbacks include `setup`, `playerEntry`,
`playerAction`, `changedMap`, `playerDisconnected`, `playerLeft`,
`scheduledTimeout`, and `finished`. Timers and state belong to each instance;
see `src/scripting/event/EventInstanceManager.java` for API details.

## Current functionality

- Quests run over the client's own bulbs and dialogues. The server checks every
  request against the WZ conditions (GMs included), answers with QUEST_RESULT and
  has no quest list at the NPC: a click there runs the NPC script, then a String.wz
  line, then the fallback text. Unknown conditions prevent the transaction.
- Starting maps and portals come from settings; character slots come from the
  account. Roger's quest persists current HP in the database, separately from
  maximum HP. Healing uses WZ item data. New characters on accounts with
  `accounts.gm > 0` use the configured GM starting values. Maps, jobs, and equipment
  are checked against WZ data. Existing characters retain their saved values.
- Equipped cash items are loaded from the database for character selection.
  They cover normal equipment; unequipping and logging in again preserve the
  saved state. Cash weapons use their own native appearance field.
- Players in the same map, channel, and event instance see each other's
  appearance and movement. The field removes players when they leave.
- Accepted buddies can check each other's map or channel. The buddy list's
  **My Status** setting applies for the current connection. An offline status
  hides the player's presence and location from buddies.
- Ordinary WZ monsters share state within each channel and map. Supported actions
  include spawning, controller changes, ordinary movement messages, regular melee
  attacks without skills, HP display, death, and respawn. `mobTime` and
  `createMobInterval` come from WZ data. EXP and matching active quest kill counters
  are persisted together on a confirmed kill. Missing or unsupported monster
  templates are logged.
- Monster and quest EXP can trigger automatic level-ups up to level 100. Excess
  EXP carries into the next level. Level-ups restore HP and MP to their new
  maximums, and monster EXP appears in the client reward feed.
  HP/MP growth and job-advancement bonuses are defined in Java: `ClassicFormulas`
  holds the fixed Classic job formulas, and `GameRuntimeStore.growVitals` applies
  them for each newly earned level and for late first-job catch-up. Levels 2..10
  grant +16 HP/+12 MP for every job; from level 11, Beginner gains +16/+12,
  Warrior +28/+12, Magician +16/+22, and Bowman/Thief +22/+17.
  GM keeps its existing +12..16 HP/+10..12 MP ranges from level 11 in Java.
  The former `levelup.*` properties are no longer read. Job advancement increases
  maxima without refilling vitals; repeating an already rewarded level grants no growth.
- The Beauty Album stores three slots each for hair, face, and skin per character.
  Players can save their current look, apply a saved look, or delete a saved slot.

Skill attacks, server-side damage calculation and range checks, player injury
and death, drops, and separate PQ monster instances are still incomplete. The
server checks regular attacks for packet structure, value ranges, and target
state. Damage values come from the client.
Empty drop tables do not generate automatic loot.

`MonsterDropCreator.bat --help` or `sh MonsterDropCreator.sh --help` describes
optional SQL export from explicit MonsterBook reward entries. The tool stops
when no matching WZ drop list is available. It does not open a database, overwrite
an output file, or import v70 monster lists. Its labeled drop chances follow the
reference's estimation rules, rather than authentic Classic drop probabilities.

Create game accounts with `create-account NAME`; the terminal prompts for a
password of at least twelve characters. Names allow 3Ã¢â‚¬â€œ24 letters, digits, or
underscores. Use `create-gm-account NAME` for deliberately privileged accounts.
Automation can set `MSCWP_ACCOUNT_PASSWORD`; without a console or password
environment variable, generation requires an existing protected `credentials.txt`
in the private directory.

## License

[AGPL-3.0](LICENSE). Original OdinMS, MoopleDEV, and MoopleEurope copyright notices
and author attributions are preserved. Project additions use
`Credits: NagasakiGG`. Client binaries, proprietary game data, and private
credentials do not belong in the public source package.

### Third-party components

- **Cosmic** (https://github.com/P0nk/Cosmic, AGPL-3.0). `sql/monsterdrop.sql` takes its base drop rates from Cosmic's
  `152-drop-data.sql`; `tools/drops/convert_drops.py` does the conversion.
- **MySQL Connector/J 8.4.0** (`lib/mysql-connector-j-8.4.0.jar`), GPLv2 with the Universal FOSS Exception
  (https://oss.oracle.com/licenses/universal-foss-exception/). It is shipped unchanged, and its license terms are in
  the jar.
- **WzComparerR2** by Kagamia Studio (https://github.com/Kagamia/WzComparerR2, MIT). It served only as a reference
  for the `.ms` pack format. No code is copied; `provider.wz.MsPack` is an independent implementation.
