-- NagaClassic / MSCW - empty MySQL 8.4 database
-- Credits: NagasakiGG
-- Reference: MoopleEurope-v70 SQL/MoopleDEV.sql and SQL/MonsterDrops.sql.
-- All reference columns of the eight supported core tables are present.
-- Classic keeps BIGINT IDs and EXP, UTF-8, 24-character account storage and 255-character password hashes.
-- Classic-specific state preserves tiered SP, chosen initial stats, AP resets, reward idempotence,
-- cash purchase serials/limits/gifts, requester identity and original quest acceptance time.
-- inventoryitems.expiration uses 0 for permanent; queststatus.time stores exact milliseconds.
-- Both conventions are intentionally retained to preserve existing data and native packet timestamps.
-- Zero birthday/tempban values in the old reference use NULL for strict MySQL 8 compatibility.
-- Added reference columns reserve schema compatibility; they do not implement missing gameplay systems.
-- Schema-only export: no accounts, characters, passwords or other row data.
-- Existing tables are preserved. Import into an empty database for a fresh setup.

-- MySQL dump 10.13  Distrib 8.4.13, for Win64 (x86_64)
--
-- Host: 127.0.0.1    Database: nagaclassic_mscw
-- ------------------------------------------------------
-- Server version	8.4.13

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Current Database: `nagaclassic_mscw`
--

CREATE DATABASE /*!32312 IF NOT EXISTS*/ `nagaclassic_mscw` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci */ /*!80016 DEFAULT ENCRYPTION='N' */;

USE `nagaclassic_mscw`;

--
-- Table structure for table `accounts`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE IF NOT EXISTS `accounts` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `name` varchar(24) COLLATE utf8mb4_unicode_ci NOT NULL,
  `password` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `banned` tinyint(1) NOT NULL DEFAULT '0',
  `gm` tinyint(1) NOT NULL DEFAULT '0',
  `gmspawn` tinyint(1) NOT NULL DEFAULT '0',
  `nxCredit` int NOT NULL DEFAULT '0',
  `createdat` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `salt` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `pin` varchar(10) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `pic` varchar(26) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `loggedin` tinyint NOT NULL DEFAULT '0',
  `lastlogin` timestamp NULL DEFAULT NULL,
  `birthday` date DEFAULT NULL,
  `banreason` text COLLATE utf8mb4_unicode_ci,
  `banmessage` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `macs` tinytext COLLATE utf8mb4_unicode_ci,
  `maplePoint` int DEFAULT NULL,
  `nxPrepaid` int DEFAULT NULL,
  `characterslots` tinyint NOT NULL DEFAULT '5',
  `gender` tinyint NOT NULL DEFAULT '10',
  `tempban` timestamp NULL DEFAULT NULL,
  `greason` tinyint NOT NULL DEFAULT '0',
  `tos` tinyint NOT NULL DEFAULT '0',
  `clientusergm` tinyint NOT NULL DEFAULT '1',
  PRIMARY KEY (`id`),
  UNIQUE KEY `account_name` (`name`),
  CONSTRAINT `accounts_nx` CHECK ((`nxCredit` >= 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `buddies`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE IF NOT EXISTS `buddies` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `characterid` bigint unsigned NOT NULL,
  `buddyid` bigint unsigned NOT NULL,
  `pending` tinyint(1) NOT NULL DEFAULT '1',
  `group` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'Default Group',
  `requestedby` bigint unsigned NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `buddy_pair` (`characterid`,`buddyid`),
  KEY `buddy_contact` (`buddyid`),
  KEY `buddy_requester` (`requestedby`),
  CONSTRAINT `buddy_contact` FOREIGN KEY (`buddyid`) REFERENCES `characters` (`id`) ON DELETE CASCADE,
  CONSTRAINT `buddy_owner` FOREIGN KEY (`characterid`) REFERENCES `characters` (`id`) ON DELETE CASCADE,
  CONSTRAINT `buddy_requester` FOREIGN KEY (`requestedby`) REFERENCES `characters` (`id`) ON DELETE CASCADE,
  CONSTRAINT `buddy_self` CHECK ((`characterid` <> `buddyid`))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `characters`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE IF NOT EXISTS `characters` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `accountid` bigint unsigned NOT NULL,
  `name` varchar(24) COLLATE utf8mb4_unicode_ci NOT NULL,
  `level` smallint unsigned NOT NULL DEFAULT '1',
  `job` int unsigned NOT NULL DEFAULT '0',
  `str` smallint NOT NULL DEFAULT '12',
  `dex` smallint NOT NULL DEFAULT '5',
  `int` smallint NOT NULL DEFAULT '4',
  `luk` smallint NOT NULL DEFAULT '4',
  `hp` int NOT NULL DEFAULT '50',
  `mp` int NOT NULL DEFAULT '5',
  `maxhp` int NOT NULL DEFAULT '50',
  `maxmp` int NOT NULL DEFAULT '5',
  `meso` int NOT NULL DEFAULT '0',
  `exp` bigint NOT NULL DEFAULT '0',
  `safetyCharmRevive` tinyint(1) NOT NULL DEFAULT '0',
  `ap` smallint unsigned NOT NULL DEFAULT '0',
  `sp` int unsigned NOT NULL DEFAULT '0',
  `beginnerSp` int unsigned NOT NULL DEFAULT '0',
  `secondJobSp` int unsigned NOT NULL DEFAULT '0',
  `thirdJobSp` int unsigned NOT NULL DEFAULT '0',
  `rewardedLevel` smallint unsigned NOT NULL DEFAULT '1',
  `rewardedAdvancement` tinyint unsigned NOT NULL DEFAULT '0',
  `initialStr` smallint NOT NULL DEFAULT '12',
  `initialDex` smallint NOT NULL DEFAULT '5',
  `initialInt` smallint NOT NULL DEFAULT '4',
  `initialLuk` smallint NOT NULL DEFAULT '4',
  `hpApUsed` smallint unsigned NOT NULL DEFAULT '0',
  `mpApUsed` smallint unsigned NOT NULL DEFAULT '0',
  `noCooldown` tinyint(1) NOT NULL DEFAULT '0',
  `gender` tinyint unsigned NOT NULL DEFAULT '0',
  `skincolor` tinyint unsigned NOT NULL DEFAULT '0',
  `face` int NOT NULL DEFAULT '0',
  `hair` int NOT NULL DEFAULT '0',
  `map` int unsigned NOT NULL DEFAULT '1',
  `spawnpoint` tinyint unsigned NOT NULL DEFAULT '0',
  `gm` tinyint(1) NOT NULL DEFAULT '0',
  `createdate` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `world` int NOT NULL DEFAULT '0',
  `hpMpUsed` int unsigned NOT NULL DEFAULT '0',
  `fame` int NOT NULL DEFAULT '0',
  `party` int NOT NULL DEFAULT '0',
  `buddyCapacity` int NOT NULL DEFAULT '25',
  `rank` int unsigned NOT NULL DEFAULT '1',
  `rankMove` int NOT NULL DEFAULT '0',
  `jobRank` int unsigned NOT NULL DEFAULT '1',
  `jobRankMove` int NOT NULL DEFAULT '0',
  `guildid` int unsigned NOT NULL DEFAULT '0',
  `guildrank` int unsigned NOT NULL DEFAULT '5',
  `messengerid` int unsigned NOT NULL DEFAULT '0',
  `messengerposition` int unsigned NOT NULL DEFAULT '4',
  `mountlevel` int NOT NULL DEFAULT '1',
  `mountexp` int NOT NULL DEFAULT '0',
  `mounttiredness` int NOT NULL DEFAULT '0',
  `omokwins` int NOT NULL DEFAULT '0',
  `omoklosses` int NOT NULL DEFAULT '0',
  `omokties` int NOT NULL DEFAULT '0',
  `matchcardwins` int NOT NULL DEFAULT '0',
  `matchcardlosses` int NOT NULL DEFAULT '0',
  `matchcardties` int NOT NULL DEFAULT '0',
  `MerchantMesos` int DEFAULT '0',
  `HasMerchant` tinyint DEFAULT '0',
  `equipslots` int NOT NULL DEFAULT '24',
  `useslots` int NOT NULL DEFAULT '24',
  `setupslots` int NOT NULL DEFAULT '24',
  `etcslots` int NOT NULL DEFAULT '24',
  `familyId` int NOT NULL DEFAULT '-1',
  `monsterbookcover` int NOT NULL DEFAULT '0',
  `allianceRank` int NOT NULL DEFAULT '5',
  `vanquisherStage` int unsigned NOT NULL DEFAULT '0',
  `dojoPoints` int unsigned NOT NULL DEFAULT '0',
  `lastDojoStage` int unsigned NOT NULL DEFAULT '0',
  `finishedDojoTutorial` tinyint unsigned NOT NULL DEFAULT '0',
  `vanquisherKills` int unsigned NOT NULL DEFAULT '0',
  `summonValue` int unsigned NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `character_name` (`name`),
  KEY `character_account` (`accountid`),
  KEY `character_guild` (`guildid`,`id`),
  CONSTRAINT `characters_account` FOREIGN KEY (`accountid`) REFERENCES `accounts` (`id`),
  CONSTRAINT `characters_level` CHECK ((`level` between 1 and 200)),
  CONSTRAINT `characters_progression` CHECK (((`exp` >= 0) and (`ap` <= 32767) and (`rewardedLevel` between 1 and 200) and (`rewardedAdvancement` between 0 and 3))),
  CONSTRAINT `characters_stats` CHECK (((`str` >= 0) and (`dex` >= 0) and (`int` >= 0) and (`luk` >= 0))),
  CONSTRAINT `characters_vitals` CHECK (((`hp` between 0 and 2000000000) and (`mp` between 0 and 2000000000)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `characterbeautyalbum`
--

CREATE TABLE IF NOT EXISTS `characterbeautyalbum` (
  `characterid` bigint unsigned NOT NULL,
  `category` tinyint unsigned NOT NULL,
  `slot` tinyint unsigned NOT NULL,
  `appearance` int unsigned NOT NULL,
  PRIMARY KEY (`characterid`, `category`, `slot`),
  CONSTRAINT `characterbeautyalbum_character` FOREIGN KEY (`characterid`) REFERENCES `characters` (`id`) ON DELETE CASCADE,
  CONSTRAINT `characterbeautyalbum_slot` CHECK (`category` <= 2 AND `slot` < IF(`category` = 2, 12, 24))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

--
-- Table structure for table `drop_data`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE IF NOT EXISTS `drop_data` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `dropperid` int NOT NULL,
  `itemid` int NOT NULL DEFAULT '0',
  `minimum_quantity` int NOT NULL DEFAULT '1',
  `maximum_quantity` int NOT NULL DEFAULT '1',
  `questid` int NOT NULL DEFAULT '0',
  `chance` int NOT NULL DEFAULT '0',
  `valid_from` date DEFAULT NULL,
  `valid_until` date DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `mobid` (`dropperid`)
) ENGINE=MyISAM DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `drop_data_global`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE IF NOT EXISTS `drop_data_global` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `continent` int NOT NULL,
  `dropType` tinyint(1) NOT NULL DEFAULT '0',
  `itemid` int NOT NULL DEFAULT '0',
  `minimum_quantity` int NOT NULL DEFAULT '1',
  `maximum_quantity` int NOT NULL DEFAULT '1',
  `questid` int NOT NULL DEFAULT '0',
  `chance` int NOT NULL DEFAULT '0',
  `comments` varchar(45) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `mobid` (`continent`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci ROW_FORMAT=DYNAMIC;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `guilds`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE IF NOT EXISTS `guilds` (
  `guildid` int unsigned NOT NULL AUTO_INCREMENT,
  `world` int NOT NULL DEFAULT '0',
  `name` varchar(12) COLLATE utf8mb4_unicode_ci NOT NULL,
  `leader` bigint unsigned NOT NULL,
  `capacity` int unsigned NOT NULL DEFAULT '20',
  `logoBG` smallint unsigned NOT NULL DEFAULT '0',
  `logoBGColor` tinyint unsigned NOT NULL DEFAULT '0',
  `logo` smallint unsigned NOT NULL DEFAULT '0',
  `logoColor` tinyint unsigned NOT NULL DEFAULT '0',
  `rank1title` varchar(12) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `rank2title` varchar(12) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `rank3title` varchar(12) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `rank4title` varchar(12) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `rank5title` varchar(12) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `rank1perms` int unsigned NOT NULL DEFAULT '8253',
  `rank2perms` int unsigned NOT NULL DEFAULT '8253',
  `rank3perms` int unsigned NOT NULL DEFAULT '5',
  `rank4perms` int unsigned NOT NULL DEFAULT '1',
  `rank5perms` int unsigned NOT NULL DEFAULT '0',
  `notice1` varchar(150) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `notice2` varchar(150) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `notice3` varchar(150) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `description` varchar(150) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `tagExpires` timestamp NULL DEFAULT NULL,
  `lastActive` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `created` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`guildid`),
  UNIQUE KEY `guild_name` (`world`,`name`),
  KEY `guild_leader` (`leader`),
  CONSTRAINT `guild_leader` FOREIGN KEY (`leader`) REFERENCES `characters` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `inventoryequipment`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE IF NOT EXISTS `inventoryequipment` (
  `inventoryequipmentid` bigint unsigned NOT NULL AUTO_INCREMENT,
  `inventoryitemid` bigint unsigned NOT NULL,
  `equipposition` tinyint unsigned NOT NULL,
  `upgradeslots` int NOT NULL DEFAULT '0',
  `level` int NOT NULL DEFAULT '0',
  `str` int NOT NULL DEFAULT '0',
  `dex` int NOT NULL DEFAULT '0',
  `int` int NOT NULL DEFAULT '0',
  `luk` int NOT NULL DEFAULT '0',
  `hp` int NOT NULL DEFAULT '0',
  `mp` int NOT NULL DEFAULT '0',
  `watk` int NOT NULL DEFAULT '0',
  `matk` int NOT NULL DEFAULT '0',
  `wdef` int NOT NULL DEFAULT '0',
  `mdef` int NOT NULL DEFAULT '0',
  `acc` int NOT NULL DEFAULT '0',
  `avoid` int NOT NULL DEFAULT '0',
  `hands` int NOT NULL DEFAULT '0',
  `speed` int NOT NULL DEFAULT '0',
  `jump` int NOT NULL DEFAULT '0',
  `locked` int NOT NULL DEFAULT '0',
  `vicious` int unsigned NOT NULL DEFAULT '0',
  `itemlevel` int NOT NULL DEFAULT '1',
  `itemexp` int unsigned NOT NULL DEFAULT '0',
  `ringid` int NOT NULL DEFAULT '-1',
  PRIMARY KEY (`inventoryequipmentid`),
  UNIQUE KEY `equipment_item` (`inventoryitemid`),
  CONSTRAINT `equipment_item` FOREIGN KEY (`inventoryitemid`) REFERENCES `inventoryitems` (`inventoryitemid`) ON DELETE CASCADE,
  CONSTRAINT `equipment_position` CHECK ((`equipposition` between 1 and 31))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `inventoryitems`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE IF NOT EXISTS `inventoryitems` (
  `inventoryitemid` bigint unsigned NOT NULL AUTO_INCREMENT,
  `type` tinyint unsigned NOT NULL DEFAULT '1',
  `characterid` bigint unsigned DEFAULT NULL,
  `accountid` bigint unsigned NOT NULL,
  `itemid` int unsigned NOT NULL,
  `inventorytype` tinyint unsigned NOT NULL DEFAULT '0',
  `position` smallint NOT NULL DEFAULT '0',
  `quantity` int unsigned NOT NULL DEFAULT '1',
  `owner` varchar(24) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `petid` bigint NOT NULL DEFAULT '-1',
  `flag` int NOT NULL DEFAULT '0',
  `expiration` bigint NOT NULL DEFAULT '0',
  `giftFrom` varchar(24) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `cash` tinyint(1) NOT NULL DEFAULT '0',
  `sn` int unsigned NOT NULL DEFAULT '0',
  `purchasedby` bigint unsigned DEFAULT NULL,
  `purchasesn` int unsigned DEFAULT NULL,
  `giftMessage` varchar(73) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `petlife` bigint NOT NULL DEFAULT '0',
  `consumed` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`inventoryitemid`),
  UNIQUE KEY `inventory_position` (`characterid`,`inventorytype`,`position`),
  KEY `inventory_account` (`accountid`,`cash`),
  KEY `inventory_purchases` (`purchasedby`,`purchasesn`),
  CONSTRAINT `inventory_account` FOREIGN KEY (`accountid`) REFERENCES `accounts` (`id`) ON DELETE CASCADE,
  CONSTRAINT `inventory_character` FOREIGN KEY (`characterid`) REFERENCES `characters` (`id`) ON DELETE CASCADE,
  CONSTRAINT `inventory_purchaser` FOREIGN KEY (`purchasedby`) REFERENCES `accounts` (`id`) ON DELETE SET NULL,
  CONSTRAINT `inventory_values` CHECK (((`itemid` > 0) and (`quantity` <= 65535) and (`expiration` >= 0) and (`petlife` >= 0)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `keymap` (function keys that differ from the client default)
--

CREATE TABLE IF NOT EXISTS `keymap` (
  `characterid` bigint unsigned NOT NULL,
  `preset` tinyint unsigned NOT NULL,
  `key` tinyint unsigned NOT NULL,
  `type` tinyint unsigned NOT NULL,
  `action` int NOT NULL,
  PRIMARY KEY (`characterid`,`preset`,`key`),
  CONSTRAINT `keymap_character` FOREIGN KEY (`characterid`) REFERENCES `characters` (`id`) ON DELETE CASCADE,
  CONSTRAINT `keymap_slot` CHECK (((`preset` < 4) and (`key` < 89)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

--
-- Table structure for table `quickslot` (the 32 quick slot keys; no row keeps the client default)
--

CREATE TABLE IF NOT EXISTS `quickslot` (
  `characterid` bigint unsigned NOT NULL,
  `slots` binary(128) NOT NULL,
  PRIMARY KEY (`characterid`),
  CONSTRAINT `quickslot_character` FOREIGN KEY (`characterid`) REFERENCES `characters` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

--
-- Table structure for table `pet_autopotion` (pet auto HP/MP potion item IDs; C2S 0x0199 modes 1..2, S2C 0x05F4..0x05F5)
--

CREATE TABLE IF NOT EXISTS `pet_autopotion` (
  `characterid` bigint unsigned NOT NULL,
  `hp_item` int unsigned NOT NULL DEFAULT '0',
  `mp_item` int unsigned NOT NULL DEFAULT '0',
  PRIMARY KEY (`characterid`),
  CONSTRAINT `pet_autopotion_character` FOREIGN KEY (`characterid`) REFERENCES `characters` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

--
-- Table structure for table `questprogress`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE IF NOT EXISTS `questprogress` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `queststatusid` bigint unsigned NOT NULL,
  `progressid` int NOT NULL,
  `progress` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  PRIMARY KEY (`id`),
  UNIQUE KEY `quest_progress` (`queststatusid`,`progressid`),
  CONSTRAINT `progress_quest` FOREIGN KEY (`queststatusid`) REFERENCES `queststatus` (`queststatusid`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `queststatus`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE IF NOT EXISTS `queststatus` (
  `queststatusid` bigint unsigned NOT NULL AUTO_INCREMENT,
  `characterid` bigint unsigned NOT NULL,
  `quest` int unsigned NOT NULL,
  `status` tinyint unsigned NOT NULL DEFAULT '1',
  `time` bigint unsigned NOT NULL DEFAULT '0',
  `forfeited` int unsigned NOT NULL DEFAULT '0',
  `started` timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`queststatusid`),
  UNIQUE KEY `character_quest` (`characterid`,`quest`),
  CONSTRAINT `quest_character` FOREIGN KEY (`characterid`) REFERENCES `characters` (`id`) ON DELETE CASCADE,
  CONSTRAINT `quest_status` CHECK ((`status` in (0,1,2)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `skills`
--

/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE IF NOT EXISTS `skills` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `characterid` bigint unsigned NOT NULL,
  `skillid` int unsigned NOT NULL,
  `skilllevel` int unsigned NOT NULL DEFAULT '0',
  `masterlevel` int unsigned NOT NULL DEFAULT '0',
  `expiration` bigint NOT NULL DEFAULT '-1',
  PRIMARY KEY (`id`),
  UNIQUE KEY `character_skill` (`characterid`,`skillid`),
  CONSTRAINT `skills_character` FOREIGN KEY (`characterid`) REFERENCES `characters` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `storages`
--

CREATE TABLE IF NOT EXISTS `storages` (
  `storageid` bigint unsigned NOT NULL AUTO_INCREMENT,
  `accountid` bigint unsigned NOT NULL,
  `world` int NOT NULL DEFAULT '0',
  `slots` tinyint unsigned NOT NULL DEFAULT '4',
  `meso` bigint unsigned NOT NULL DEFAULT '0',
  PRIMARY KEY (`storageid`),
  UNIQUE KEY `storage_account` (`accountid`,`world`),
  CONSTRAINT `storage_account` FOREIGN KEY (`accountid`) REFERENCES `accounts` (`id`) ON DELETE CASCADE,
  CONSTRAINT `storage_values` CHECK (((`slots` <= 48) and (`meso` <= 2147483647)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

--
-- Table structure for table `storageitems`
--

CREATE TABLE IF NOT EXISTS `storageitems` (
  `inventoryitemid` bigint unsigned NOT NULL,
  `storageid` bigint unsigned NOT NULL,
  PRIMARY KEY (`inventoryitemid`),
  KEY `storageitem_storage` (`storageid`),
  CONSTRAINT `storageitem_item` FOREIGN KEY (`inventoryitemid`) REFERENCES `inventoryitems` (`inventoryitemid`) ON DELETE CASCADE,
  CONSTRAINT `storageitem_storage` FOREIGN KEY (`storageid`) REFERENCES `storages` (`storageid`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `shops` (
  `shopid` int unsigned NOT NULL,
  `npcid` int unsigned NOT NULL,
  PRIMARY KEY (`shopid`),
  UNIQUE KEY `shops_npcid` (`npcid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `shopitems` (
  `shopitemid` int unsigned NOT NULL AUTO_INCREMENT,
  `shopid` int unsigned NOT NULL,
  `itemid` int unsigned NOT NULL,
  `price` int unsigned NOT NULL DEFAULT 0,
  `position` int unsigned NOT NULL DEFAULT 0,
  `reqitem` int unsigned NOT NULL DEFAULT 0,
  `reqitemq` int unsigned NOT NULL DEFAULT 0,
  `citizenship_discount` tinyint unsigned NOT NULL DEFAULT 0,
  `citizenship_town` tinyint unsigned NOT NULL DEFAULT 0,
  `citizenship_grade` tinyint unsigned NOT NULL DEFAULT 0,
  PRIMARY KEY (`shopitemid`),
  KEY `shopitems_shop` (`shopid`),
  CONSTRAINT `shopitems_shop` FOREIGN KEY (`shopid`) REFERENCES `shops` (`shopid`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- NPC shop catalog from MeowDB (42 selling NPCs, 962 items)
START TRANSACTION;
DELETE FROM `shopitems`;
DELETE FROM `shops`;
INSERT INTO `shops` (`shopid`, `npcid`) VALUES
  (21, 21), -- Lucy (Grocer) - Rainbow Street: Amherst Department Store
  (16, 16), -- Pan (Armor Seller) - Maple Road: Southperry Armor Store
  (20, 20), -- Sid (Weapon Seller) - Rainbow Street: Amherst Weapon Store
  (109, 109), -- Mina (Grocer) - Victoria Road: Lith Harbor Department Store
  (108, 108), -- Natasha (Armor Seller) - Victoria Road: Lith Harbor Armor Shop
  (110, 110), -- Silver (Weapon Seller) - Victoria Road: Lith Harbor Weapon Shop
  (209, 209), -- Doofus (Pet Food Merchant) - Victoria Road: Henesys Market
  (234, 234), -- Flint (Town Scroll Shop) - Victoria Road: Henesys Town Hall
  (210, 210), -- Karl (Weapon Seller) - Victoria Road: Henesys Weapon Store
  (212, 212), -- Luna (Grocer) - Victoria Road: Henesys Department Store
  (233, 233), -- Oak (Town Furnishings) - Victoria Road: Henesys Town Hall
  (232, 232), -- Raymond (Town General Store) - Victoria Road: Henesys Town Hall
  (211, 211), -- Sam (Armor Seller) - Victoria Road: Henesys Weapon Store
  (310, 310), -- Flora the Fairy (Weapon Seller) - Victoria Road: Ellinia Weapon Store
  (312, 312), -- Len the Fairy (Grocer) - Victoria Road: Ellinia Department Store
  (311, 311), -- Serabi the Fairy (Armor Seller) - Victoria Road: Ellinia Weapon Store
  (509, 509), -- Arturo (Grocer) - Victoria Road: Perion Department Store
  (508, 508), -- Harry (Armor Seller) - Victoria Road: Perion Weapon Store
  (507, 507), -- River (Weapon Seller) - Victoria Road: Perion Weapon Store
  (430, 430), -- Ben (City Scroll Shop) - Victoria Road: Kerning City Civic Center
  (408, 408), -- Cutthroat Manny (Weapon Seller) - Victoria Road: Kerning City Self-Defence Item Store
  (409, 409), -- Don Hwang (Armor Seller) - Victoria Road: Kerning City Self-Defence Item Store
  (410, 410), -- Dr. Faymus (Grocer) - Victoria Road: Kerning City Pharmacy
  (428, 428), -- Max (City General Store) - Victoria Road: Kerning City Civic Center
  (429, 429), -- Weston (City Furnishings) - Victoria Road: Kerning City Civic Center
  (800, 800), -- Valen (Grocer) - Florina Road: Florina Beach
  (607, 607), -- Mr. Sweatbottom (Sauna Manager) - Dungeon: Regular Sauna
  (614, 614), -- 24 Hr Mobile Store (Mobile Store) - Dungeon: Ant Tunnel Park
  (700, 700), -- Luma (Grocer) - Shallow Passage: Cave Fairy Store
  (707, 707), -- Nyroth (Hollow Furnishings) - Shallow Passage: Cave Fairy Sanctuary
  (716, 716), -- Sylka (Wandering Peddler) - Deep Passage: Bygone Days
  (709, 709), -- Torin (Armor Seller) - Shallow Passage: Cave Fairy Store
  (416, 416), -- Tulcus (Scroll Seller) - Warning Street: The Swamp of Despair II
  (318, 318), -- El Moth (Scroll Seller) - Victoria Road: The Tree That Grew III
  (1025, 1025), -- Barun (Scroll Seller) - Orbis: Orbis Tower <11th Floor>
  (1014, 1014), -- Edel the Fairy (Grocer) - Orbis: Orbis Department Store
  (1012, 1012), -- Neri the Fairy (Weapon Seller) - Orbis: Orbis Weapon Store
  (1013, 1013), -- Nuri the Fairy (Armor Seller) - Orbis: Orbis Weapon Store
  (1116, 1116), -- Glibber (Merchant) - El Nath: Ice Valley II
  (1114, 1114), -- Hana (Grocer) - El Nath: El Nath Department Store
  (1113, 1113), -- Rumi (Armor Seller) - El Nath: El Nath Weapon Store
  (1112, 1112); -- Scott (Weapon Seller) - El Nath: El Nath Weapon Store
INSERT INTO `shopitems` (`shopid`, `itemid`, `price`, `position`, `reqitem`, `reqitemq`, `citizenship_discount`, `citizenship_town`, `citizenship_grade`) VALUES
  (21, 2000000, 50, 1, 0, 0, 0, 0, 0), -- Red Potion
  (21, 2000001, 150, 2, 0, 0, 0, 0, 0), -- Orange Potion
  (21, 2010001, 20, 3, 0, 0, 0, 0, 0), -- Apple
  (21, 2010002, 30, 4, 0, 0, 0, 0, 0), -- Egg
  (21, 2010004, 50, 5, 0, 0, 0, 0, 0), -- Orange
  (21, 2120000, 35, 6, 0, 0, 0, 0, 0), -- Pet Food
  (16, 1040001, 50, 1, 0, 0, 0, 0, 0), -- White Undershirt
  (16, 1040002, 50, 2, 0, 0, 0, 0, 0), -- Grey T-Shirt
  (16, 1040003, 50, 3, 0, 0, 0, 0, 0), -- Undershirt
  (16, 1041001, 50, 4, 0, 0, 0, 0, 0), -- White Tube Top
  (16, 1041002, 50, 5, 0, 0, 0, 0, 0), -- Yellow T-Shirt
  (16, 1041003, 50, 6, 0, 0, 0, 0, 0), -- Green T-Shirt
  (16, 1041004, 50, 7, 0, 0, 0, 0, 0), -- Red-Striped top
  (16, 1060001, 50, 8, 0, 0, 0, 0, 0), -- Blue Jeans Shorts
  (16, 1060002, 50, 9, 0, 0, 0, 0, 0), -- Brown Cotton Shorts
  (16, 1061001, 50, 10, 0, 0, 0, 0, 0), -- Red Miniskirt
  (16, 1061002, 50, 11, 0, 0, 0, 0, 0), -- Indigo Miniskirt
  (16, 1072000, 50, 12, 0, 0, 0, 0, 0), -- Leather Sandals
  (16, 1072001, 50, 13, 0, 0, 0, 0, 0), -- Red Rubber Boots
  (20, 1302000, 50, 1, 0, 0, 0, 0, 0), -- Sword
  (20, 1312000, 50, 2, 0, 0, 0, 0, 0), -- Hand Axe
  (20, 1322000, 50, 3, 0, 0, 0, 0, 0), -- Wooden Club
  (20, 1332000, 500, 4, 0, 0, 0, 0, 0), -- Razor
  (109, 3010003, 1000, 1, 0, 0, 0, 0, 0), -- Sky-blue Wooden Chair
  (109, 2000000, 50, 2, 0, 0, 0, 0, 0), -- Red Potion
  (109, 2000001, 150, 3, 0, 0, 0, 0, 0), -- Orange Potion
  (109, 2000002, 350, 4, 0, 0, 0, 0, 0), -- White Potion
  (109, 2000003, 220, 5, 0, 0, 0, 0, 0), -- Blue Potion
  (109, 2002000, 500, 6, 0, 0, 0, 0, 0), -- Warrior Potion
  (109, 2002004, 500, 7, 0, 0, 0, 0, 0), -- Speed Potion
  (109, 2010001, 20, 8, 0, 0, 0, 0, 0), -- Apple
  (109, 2010003, 80, 9, 0, 0, 0, 0, 0), -- Meat
  (109, 2010004, 50, 10, 0, 0, 0, 0, 0), -- Orange
  (109, 2010005, 150, 11, 0, 0, 0, 0, 0), -- Lemon
  (109, 2120000, 35, 12, 0, 0, 0, 0, 0), -- Pet Food
  (109, 2030000, 400, 13, 0, 0, 0, 0, 0), -- Return Scroll - Nearest Town
  (109, 2030001, 500, 14, 0, 0, 0, 0, 0), -- Return Scroll to Lith Harbor
  (109, 2060000, 1, 15, 0, 0, 0, 0, 0), -- Arrow for Bow
  (109, 2061000, 1, 16, 0, 0, 0, 0, 0), -- Arrow for Crossbow
  (109, 2070000, 500, 17, 0, 0, 0, 0, 0), -- Subi Throwing-Stars
  (109, 2010002, 30, 18, 0, 0, 0, 0, 0), -- Egg
  (108, 1002000, 600, 1, 0, 0, 0, 0, 0), -- Brown Skullcap
  (108, 1002003, 600, 2, 0, 0, 0, 0, 0), -- Red Headband
  (108, 1002004, 600, 3, 0, 0, 0, 0, 0), -- Black Headband
  (108, 1002005, 600, 4, 0, 0, 0, 0, 0), -- Green Headband
  (108, 1002006, 600, 5, 0, 0, 0, 0, 0), -- Yellow Headband
  (108, 1002007, 600, 6, 0, 0, 0, 0, 0), -- Blue Headband
  (108, 1002008, 900, 7, 0, 0, 0, 0, 0), -- Black Swimming Cap
  (108, 1002009, 900, 8, 0, 0, 0, 0, 0), -- Blue Swimming Cap
  (108, 1002010, 900, 9, 0, 0, 0, 0, 0), -- Red Swimming Cap
  (108, 1002011, 1200, 10, 0, 0, 0, 0, 0), -- White Bandana
  (108, 1002032, 1800, 11, 0, 0, 0, 0, 0), -- Metal Gear
  (108, 1040013, 2400, 12, 0, 0, 0, 0, 0), -- Blue One-lined T-Shirt (M)
  (108, 1040014, 2400, 13, 0, 0, 0, 0, 0), -- Orange Sporty T-Shirt (M)
  (108, 1041014, 2400, 14, 0, 0, 0, 0, 0), -- Pink Starry Shirt (F)
  (108, 1041015, 2400, 15, 0, 0, 0, 0, 0), -- Red-Striped T-Shirt (F)
  (108, 1060003, 800, 16, 0, 0, 0, 0, 0), -- Jean Capris
  (108, 1060011, 1920, 17, 0, 0, 0, 0, 0), -- Grey Thick Sweat Pants (M)
  (108, 1072001, 50, 18, 0, 0, 0, 0, 0), -- Red Rubber Boots
  (108, 1072002, 50, 19, 0, 0, 0, 0, 0), -- Yellow Rubber Boots
  (108, 1072003, 50, 20, 0, 0, 0, 0, 0), -- Blue Rubber Boots
  (108, 1072000, 50, 21, 0, 0, 0, 0, 0), -- Leather Sandals
  (108, 1072025, 1920, 22, 0, 0, 0, 0, 0), -- Bronze Aroa Boots
  (108, 1072026, 1920, 23, 0, 0, 0, 0, 0), -- Brown Aroa Boots
  (108, 1072027, 1920, 24, 0, 0, 0, 0, 0), -- Green Aroa Boots
  (108, 1072041, 3780, 25, 0, 0, 0, 0, 0), -- Blue Ankle-strap Sandals
  (108, 1072042, 3780, 26, 0, 0, 0, 0, 0), -- Red Ankle-strap Sandals
  (108, 1072043, 3780, 27, 0, 0, 0, 0, 0), -- Brown Ankle-strap Sandals
  (110, 1092000, 2000, 1, 0, 0, 0, 0, 0), -- Stolen Fence
  (110, 1092001, 4000, 2, 0, 0, 0, 0, 0), -- Wooden Buckler
  (110, 1302000, 50, 3, 0, 0, 0, 0, 0), -- Sword
  (110, 1302001, 3000, 4, 0, 0, 0, 0, 0), -- Long Sword
  (110, 1312000, 50, 5, 0, 0, 0, 0, 0), -- Hand Axe
  (110, 1312001, 3000, 6, 0, 0, 0, 0, 0), -- Double Axe
  (110, 1322000, 50, 7, 0, 0, 0, 0, 0), -- Wooden Club
  (110, 1322001, 3000, 8, 0, 0, 0, 0, 0), -- Steel Pipe
  (110, 1332001, 1500, 9, 0, 0, 0, 0, 0), -- Fruit Knife
  (209, 2120000, 30, 1, 0, 0, 1, 0, 0), -- Pet Food
  (234, 2040400, 20000, 1, 0, 0, 0, 1, 5), -- Topwear DEF Scroll: Lesser
  (234, 2040600, 20000, 2, 0, 0, 0, 1, 5), -- Bottomwear DEF Scroll: Lesser
  (234, 2040508, 40000, 3, 0, 0, 0, 1, 7), -- Overall Armor DEX Scroll: Lesser
  (234, 2040504, 40000, 4, 0, 0, 0, 1, 7), -- Overall Armor STR Scroll: Lesser
  (234, 2040316, 40000, 5, 0, 0, 0, 1, 3), -- Earring Crit. Damage Scroll: Lesser
  (234, 2040800, 100000, 6, 0, 0, 0, 1, 9), -- Gloves Attack Scroll: Lesser
  (234, 2040804, 100000, 7, 0, 0, 0, 1, 9), -- Gloves Magic Attack Scroll: Lesser
  (210, 1452000, 5000, 1, 0, 0, 0, 0, 0), -- War Bow
  (210, 1452001, 7000, 2, 0, 0, 0, 0, 0), -- Composite Bow
  (210, 1452002, 13500, 3, 0, 0, 0, 0, 0), -- Hunter's Bow
  (210, 1452003, 16500, 4, 0, 0, 0, 0, 0), -- Battle Bow
  (210, 1462000, 5000, 5, 0, 0, 0, 0, 0), -- Crossbow
  (210, 1462001, 7000, 6, 0, 0, 0, 0, 0), -- Battle Crossbow
  (210, 1462002, 13500, 7, 0, 0, 0, 0, 0), -- Balanche
  (210, 1462003, 16500, 8, 0, 0, 0, 0, 0), -- Mountain Crossbow
  (210, 1302000, 50, 9, 0, 0, 0, 0, 0), -- Sword
  (210, 1322002, 3800, 10, 0, 0, 0, 0, 0), -- Leather Purse
  (210, 1322004, 5000, 11, 0, 0, 0, 0, 0), -- Red Brick
  (210, 1322007, 10500, 12, 0, 0, 0, 0, 0), -- Hard Briefcase
  (210, 1322010, 13500, 13, 0, 0, 0, 0, 0), -- Plunger
  (212, 2000000, 50, 1, 0, 0, 0, 0, 0), -- Red Potion
  (212, 2000001, 150, 2, 0, 0, 0, 0, 0), -- Orange Potion
  (212, 2000002, 350, 3, 0, 0, 0, 0, 0), -- White Potion
  (212, 2000003, 220, 4, 0, 0, 0, 0, 0), -- Blue Potion
  (212, 2002002, 500, 5, 0, 0, 1, 0, 0), -- Sniper Potion
  (212, 2002003, 500, 6, 0, 0, 1, 0, 0), -- Dexterity Potion
  (212, 2002004, 500, 7, 0, 0, 1, 0, 0), -- Speed Potion
  (212, 2010001, 20, 8, 0, 0, 0, 0, 0), -- Apple
  (212, 2010003, 80, 9, 0, 0, 0, 0, 0), -- Meat
  (212, 2010004, 50, 10, 0, 0, 0, 0, 0), -- Orange
  (212, 2010005, 150, 11, 0, 0, 0, 0, 0), -- Lemon
  (212, 2120000, 35, 12, 0, 0, 1, 0, 0), -- Pet Food
  (212, 4003010, 1000, 13, 0, 0, 0, 0, 0), -- Black Dye
  (212, 4003011, 1000, 14, 0, 0, 0, 0, 0), -- White Dye
  (212, 4003012, 1000, 15, 0, 0, 0, 0, 0), -- Red Dye
  (212, 4003013, 1000, 16, 0, 0, 0, 0, 0), -- Yellow Dye
  (212, 4003014, 1000, 17, 0, 0, 0, 0, 0), -- Blue Dye
  (212, 2030000, 400, 18, 0, 0, 1, 0, 0), -- Return Scroll - Nearest Town
  (212, 2060000, 1, 19, 0, 0, 0, 0, 0), -- Arrow for Bow
  (212, 2030004, 500, 20, 0, 0, 1, 0, 0), -- Return Scroll to Henesys
  (212, 2061000, 1, 21, 0, 0, 0, 0, 0), -- Arrow for Crossbow
  (212, 2070000, 500, 22, 0, 0, 0, 0, 0), -- Subi Throwing-Star
  (212, 2010002, 30, 23, 0, 0, 0, 0, 0), -- Egg
  (233, 3020000, 10000, 1, 0, 0, 0, 1, 2), -- Worn Wooden Chest
  (233, 3000000, 500, 2, 0, 0, 0, 1, 2), -- Oak Window
  (233, 3000001, 500, 3, 0, 0, 0, 1, 2), -- Cherry Lattice Window
  (233, 3000004, 500, 4, 0, 0, 0, 1, 2), -- Cherry Bookshelf
  (233, 3000007, 500, 5, 0, 0, 0, 1, 2), -- Oak Bench
  (233, 3000009, 500, 6, 0, 0, 0, 1, 2), -- Potted Sunflower
  (233, 3000010, 500, 7, 0, 0, 0, 1, 2), -- Steel Milk Can
  (233, 3000011, 500, 8, 0, 0, 0, 1, 2), -- Wooden Scrub Brush
  (233, 3000012, 500, 9, 0, 0, 0, 1, 2), -- Rope-Wrapped Jug
  (233, 3000013, 500, 10, 0, 0, 0, 1, 2), -- Corked Storage Jar
  (233, 3000014, 500, 11, 0, 0, 0, 1, 2), -- Assorted Pottery Set
  (233, 3000015, 500, 12, 0, 0, 0, 1, 2), -- Oak Barrel
  (233, 3000019, 500, 13, 0, 0, 0, 1, 2), -- Wheat Sheaves
  (233, 3000020, 500, 14, 0, 0, 0, 1, 2), -- Tomato Tree
  (233, 3000021, 500, 15, 0, 0, 0, 1, 2), -- Strawberry Patch
  (233, 3000022, 500, 16, 0, 0, 0, 1, 2), -- Tall Sunflower
  (233, 3000023, 500, 17, 0, 0, 0, 1, 2), -- Little Sunflower
  (233, 3000025, 500, 18, 0, 0, 0, 1, 2), -- Small Garden Plot
  (233, 3000008, 5000, 19, 0, 0, 0, 1, 3), -- Cherry Bench
  (233, 3000024, 10000, 20, 0, 0, 0, 1, 3), -- Yellow Butterfly
  (233, 3040000, 300000, 21, 0, 0, 0, 1, 4), -- Straw Training Dummy
  (233, 3000016, 100000, 22, 0, 0, 0, 1, 5), -- Henesys Table
  (233, 3010009, 500000, 23, 0, 0, 0, 1, 7), -- Henesys Resident's Chair
  (233, 3000017, 500000, 24, 0, 0, 0, 1, 9), -- Henesys Flag
  (233, 3000018, 1000000, 25, 0, 0, 0, 1, 10), -- Portrait of Helena
  (232, 2060001, 2, 1, 0, 0, 0, 1, 3), -- Bronze Arrows for Bows
  (232, 2061001, 2, 2, 0, 0, 0, 1, 3), -- Bronze Arrows for Crossbows
  (232, 2020001, 60, 3, 0, 0, 0, 0, 0), -- Fried Chicken
  (232, 2020005, 180, 4, 0, 0, 0, 0, 0), -- Hot Dog
  (232, 2020000, 220, 5, 0, 0, 0, 1, 2), -- Salad
  (232, 2020003, 252, 6, 0, 0, 0, 1, 4), -- Pizza
  (232, 2020004, 350, 7, 0, 0, 0, 1, 5), -- Hamburger
  (232, 2020018, 480, 8, 0, 0, 0, 1, 6), -- Mrs. Ming Ming's Stew
  (232, 2210005, 500, 9, 0, 0, 0, 1, 10), -- Orange Mushroom Daydream
  (232, 2020009, 540, 10, 0, 0, 0, 1, 6), -- Orange Juice
  (232, 2002011, 600, 11, 0, 0, 0, 0, 0), -- Supreme Sniper Potion
  (232, 2002013, 750, 12, 0, 0, 0, 1, 3), -- Sharpness Potion
  (232, 2020008, 800, 13, 0, 0, 0, 1, 7), -- Fat Sausage
  (232, 2022003, 1000, 14, 0, 0, 0, 1, 8), -- Unagi
  (232, 2020010, 1260, 15, 0, 0, 0, 1, 9), -- Grape Juice
  (232, 2000004, 3000, 16, 0, 0, 0, 1, 10), -- Elixir
  (211, 1032000, 4500, 1, 0, 0, 0, 0, 0), -- Single Earring
  (211, 1032001, 4500, 2, 0, 0, 0, 0, 0), -- Amethyst Earrings
  (211, 1002000, 600, 3, 0, 0, 0, 0, 0), -- Brown Skullcap
  (211, 1002053, 2000, 4, 0, 0, 0, 0, 0), -- Old Wisconsin
  (211, 1002073, 3900, 5, 0, 0, 0, 0, 0), -- Red Baseball Cap
  (211, 1002074, 3900, 6, 0, 0, 0, 0, 0), -- Black Baseball Cap
  (211, 1002075, 3900, 7, 0, 0, 0, 0, 0), -- Yellow Baseball Cap
  (211, 1002076, 3900, 8, 0, 0, 0, 0, 0), -- Brown Baseball Cap
  (211, 1002077, 3900, 9, 0, 0, 0, 0, 0), -- Blue Baseball Cap
  (211, 1002022, 1200, 10, 0, 0, 0, 0, 0), -- Brown Winter Hat
  (211, 1002023, 1200, 11, 0, 0, 0, 0, 0), -- Green Winter Hat
  (211, 1002043, 1800, 12, 0, 0, 0, 0, 0), -- Green Feather Hat
  (211, 1002044, 1800, 13, 0, 0, 0, 0, 0), -- Brown Feather Hat
  (211, 1002045, 1800, 14, 0, 0, 0, 0, 0), -- Blue Feather Hat
  (211, 1002046, 1800, 15, 0, 0, 0, 0, 0), -- Red Feather Hat
  (211, 1002047, 1800, 16, 0, 0, 0, 0, 0), -- Black Feather Hat
  (211, 1002063, 3600, 17, 0, 0, 0, 0, 0), -- Green Robin Hat
  (211, 1002064, 3600, 18, 0, 0, 0, 0, 0), -- Brown Robin Hat
  (211, 1002065, 3600, 19, 0, 0, 0, 0, 0), -- Red Robin Hat
  (211, 1002066, 3600, 20, 0, 0, 0, 0, 0), -- Blue Robin Hat
  (211, 1002067, 3600, 21, 0, 0, 0, 0, 0), -- Black Robin Hat
  (211, 1002090, 4500, 22, 0, 0, 0, 0, 0), -- Green Hunter
  (211, 1002091, 4500, 23, 0, 0, 0, 0, 0), -- Brown Hunter
  (211, 1002092, 4500, 24, 0, 0, 0, 0, 0), -- Red Hunter
  (211, 1002093, 4500, 25, 0, 0, 0, 0, 0), -- Blue Hunter
  (211, 1002094, 4500, 26, 0, 0, 0, 0, 0), -- Black Hunter
  (211, 1040008, 2000, 27, 0, 0, 0, 0, 0), -- Green Archer Top (M)
  (211, 1040009, 2000, 28, 0, 0, 0, 0, 0), -- Brown Archer Top (M)
  (211, 1040017, 3000, 29, 0, 0, 0, 0, 0), -- Green Leather Hoodwear (M)
  (211, 1040018, 3000, 30, 0, 0, 0, 0, 0), -- Silver Leather Hoodwear (M)
  (211, 1040026, 6000, 31, 0, 0, 0, 0, 0), -- Brown Hard Leather Top (M)
  (211, 1040033, 7500, 32, 0, 0, 0, 0, 0), -- Green Bennis Chainmail (M)
  (211, 1040034, 7500, 33, 0, 0, 0, 0, 0), -- Blue Bennis Chainmail (M)
  (211, 1040035, 7500, 34, 0, 0, 0, 0, 0), -- Red Bennis Chainmail (M)
  (211, 1040036, 7500, 35, 0, 0, 0, 0, 0), -- Black Bennis Chainmail (M)
  (211, 1041009, 2000, 36, 0, 0, 0, 0, 0), -- Green Avelin (F)
  (211, 1041010, 2000, 37, 0, 0, 0, 0, 0), -- Yellow Avelin (F)
  (211, 1041020, 3000, 38, 0, 0, 0, 0, 0), -- Green Able Armor (F)
  (211, 1041021, 3000, 39, 0, 0, 0, 0, 0), -- Yellow Able Armor (F)
  (211, 1041022, 3000, 40, 0, 0, 0, 0, 0), -- Grey Able Armor (F)
  (211, 1041031, 6000, 41, 0, 0, 0, 0, 0), -- Green Shivermail (F)
  (211, 1041032, 6000, 42, 0, 0, 0, 0, 0), -- Red Shivermail (F)
  (211, 1041033, 6000, 43, 0, 0, 0, 0, 0), -- Purple Shivermail (F)
  (211, 1041043, 7500, 44, 0, 0, 0, 0, 0), -- Yellow Bennis Chainmail (F)
  (211, 1062000, 1600, 45, 0, 0, 0, 0, 0), -- Archer Pants (M)
  (211, 1062003, 4800, 46, 0, 0, 0, 0, 0), -- Brown Hard Leather Pants
  (211, 1062004, 6000, 47, 0, 0, 0, 0, 0), -- Bennis Chain Pants
  (211, 1061007, 1600, 48, 0, 0, 0, 0, 0), -- Green Avelin Skirt (F)
  (211, 1061008, 1600, 49, 0, 0, 0, 0, 0), -- Yellow Avelin Skirt (F)
  (211, 1061016, 2400, 50, 0, 0, 0, 0, 0), -- Green Able Armor Skirt (F)
  (211, 1061017, 2400, 51, 0, 0, 0, 0, 0), -- Brown Able Skirt (F)
  (211, 1061018, 2400, 52, 0, 0, 0, 0, 0), -- Grey Able Skirt (F)
  (211, 1061026, 4800, 53, 0, 0, 0, 0, 0), -- Green Shivermail Skirt (F)
  (211, 1061027, 4800, 54, 0, 0, 0, 0, 0), -- Red Shivermail Skirt (F)
  (211, 1061028, 4800, 55, 0, 0, 0, 0, 0), -- Purple Shivermail Skirt (F)
  (211, 1072007, 1200, 56, 0, 0, 0, 0, 0), -- Green Hard Leather Boots
  (211, 1072008, 1200, 57, 0, 0, 0, 0, 0), -- Brown Hard Leather Boots
  (211, 1072018, 1800, 58, 0, 0, 0, 0, 0), -- Green Woodsman Boots
  (211, 1072019, 1800, 59, 0, 0, 0, 0, 0), -- Brown Woodsman Boots
  (211, 1072020, 1800, 60, 0, 0, 0, 0, 0), -- Blue Woodsman Boots
  (211, 1072034, 3600, 61, 0, 0, 0, 0, 0), -- Deer Huntertop
  (211, 1072035, 3600, 62, 0, 0, 0, 0, 0), -- Rabbit Huntertop
  (211, 1072036, 3600, 63, 0, 0, 0, 0, 0), -- Bear Huntertop
  (211, 1072037, 3600, 64, 0, 0, 0, 0, 0), -- Lion Huntertop
  (211, 1072058, 4680, 65, 0, 0, 0, 0, 0), -- Red Whitebottom Boots
  (211, 1072059, 4680, 66, 0, 0, 0, 0, 0), -- Orange Whitebottom Boots
  (211, 1072060, 4680, 67, 0, 0, 0, 0, 0), -- Pink Whitebottom Boots
  (211, 1072061, 4680, 68, 0, 0, 0, 0, 0), -- Blue Whitebottom Boots
  (211, 1041040, 7500, 69, 0, 0, 0, 0, 0), -- Green Bennis Chainmail (F)
  (211, 1041041, 7500, 70, 0, 0, 0, 0, 0), -- Blue Bennis Chainmail (F)
  (211, 1041042, 7500, 71, 0, 0, 0, 0, 0), -- Red Bennis Chainmail (F)
  (310, 1372000, 3000, 1, 0, 0, 0, 0, 0), -- Wooden Wand
  (310, 1372001, 5000, 2, 0, 0, 0, 0, 0), -- Hardwood Wand
  (310, 1372002, 10500, 3, 0, 0, 0, 0, 0), -- Metal Wand
  (310, 1372003, 13500, 4, 0, 0, 0, 0, 0), -- Ice Wand
  (310, 1382001, 5000, 5, 0, 0, 0, 0, 0), -- Sapphire Staff
  (310, 1382000, 3000, 6, 0, 0, 0, 0, 0), -- Wooden Staff
  (310, 1382002, 5000, 7, 0, 0, 0, 0, 0), -- Emerald Staff
  (310, 1382003, 10500, 8, 0, 0, 0, 0, 0), -- Old Wooden Staff
  (310, 1382004, 13500, 9, 0, 0, 0, 0, 0), -- Wizard Staff
  (310, 1322003, 5000, 10, 0, 0, 0, 0, 0), -- Mace
  (310, 1322008, 10500, 11, 0, 0, 0, 0, 0), -- Iron Mace
  (310, 1322011, 13500, 12, 0, 0, 0, 0, 0), -- Fusion Mace
  (310, 1302007, 14700, 13, 0, 0, 0, 0, 0), -- Sky Blue Umbrella
  (312, 2000000, 50, 1, 0, 0, 0, 0, 0), -- Red Potion
  (312, 2000001, 150, 2, 0, 0, 0, 0, 0), -- Orange Potion
  (312, 2000002, 350, 3, 0, 0, 0, 0, 0), -- White Potion
  (312, 2002001, 500, 4, 0, 0, 0, 0, 0), -- Magic Potion
  (312, 2002004, 500, 5, 0, 0, 0, 0, 0), -- Speed Potion
  (312, 2000003, 220, 6, 0, 0, 0, 0, 0), -- Blue Potion
  (312, 2010001, 20, 7, 0, 0, 0, 0, 0), -- Apple
  (312, 2010003, 80, 8, 0, 0, 0, 0, 0), -- Meat
  (312, 2010004, 50, 9, 0, 0, 0, 0, 0), -- Orange
  (312, 2010005, 150, 10, 0, 0, 0, 0, 0), -- Lemon
  (312, 2120000, 35, 11, 0, 0, 0, 0, 0), -- Pet Food
  (312, 4003010, 1000, 12, 0, 0, 0, 0, 0), -- Black Dye
  (312, 4003011, 1000, 13, 0, 0, 0, 0, 0), -- White Dye
  (312, 4003012, 1000, 14, 0, 0, 0, 0, 0), -- Red Dye
  (312, 4003013, 1000, 15, 0, 0, 0, 0, 0), -- Yellow Dye
  (312, 4003014, 1000, 16, 0, 0, 0, 0, 0), -- Blue Dye
  (312, 2030000, 400, 17, 0, 0, 0, 0, 0), -- Return Scroll - Nearest Town
  (312, 2030002, 500, 18, 0, 0, 0, 0, 0), -- Return Scroll to Ellinia
  (312, 2060000, 1, 19, 0, 0, 0, 0, 0), -- Arrow for Bow
  (312, 2061000, 1, 20, 0, 0, 0, 0, 0), -- Arrow for Crossbow
  (312, 2070000, 500, 21, 0, 0, 0, 0, 0), -- Subi Throwing-Star
  (312, 2010002, 30, 22, 0, 0, 0, 0, 0), -- Egg
  (311, 1032002, 9000, 1, 0, 0, 0, 0, 0), -- Weighted Earrings
  (311, 1032003, 9000, 2, 0, 0, 0, 0, 0), -- Yellow Square
  (311, 1032004, 11250, 3, 0, 0, 0, 0, 0), -- Gold Earrings
  (311, 1002019, 1200, 4, 0, 0, 0, 0, 0), -- Brown Apprentice Hat
  (311, 1002021, 1200, 5, 0, 0, 0, 0, 0), -- Red Apprentice Hat
  (311, 1002020, 1200, 6, 0, 0, 0, 0, 0), -- Blue Apprentice Hat
  (311, 1002038, 1800, 7, 0, 0, 0, 0, 0), -- Blue Moon Conehat
  (311, 1002039, 1800, 8, 0, 0, 0, 0, 0), -- Pink Moon Conehat
  (311, 1002040, 1800, 9, 0, 0, 0, 0, 0), -- Green Moon Conehat
  (311, 1002041, 1800, 10, 0, 0, 0, 0, 0), -- Dark Moon Conehat
  (311, 1002042, 1800, 11, 0, 0, 0, 0, 0), -- Brown Moon Conehat
  (311, 1002060, 3600, 12, 0, 0, 0, 0, 0), -- Blue Wizardry Hat
  (311, 1002061, 3600, 13, 0, 0, 0, 0, 0), -- Red Wizardry Hat
  (311, 1002062, 3600, 14, 0, 0, 0, 0, 0), -- Green Wizardry Hat
  (311, 1040006, 2000, 15, 0, 0, 0, 0, 0), -- Blue Training Shirt
  (311, 1040007, 2000, 16, 0, 0, 0, 0, 0), -- Brown Training Shirt
  (311, 1040023, 6000, 17, 0, 0, 0, 0, 0), -- Blue Split Piece
  (311, 1040024, 6000, 18, 0, 0, 0, 0, 0), -- Orange Split Piece
  (311, 1040025, 6000, 19, 0, 0, 0, 0, 0), -- Black Split Piece
  (311, 1041007, 2000, 20, 0, 0, 0, 0, 0), -- Black Armine
  (311, 1041008, 2000, 21, 0, 0, 0, 0, 0), -- Green Armine
  (311, 1041016, 3000, 22, 0, 0, 0, 0, 0), -- Purple Arianne
  (311, 1041017, 3000, 23, 0, 0, 0, 0, 0), -- Green Arianne
  (311, 1041018, 3000, 24, 0, 0, 0, 0, 0), -- Pink Arianne
  (311, 1041019, 3000, 25, 0, 0, 0, 0, 0), -- Yellow Arianne
  (311, 1041028, 6000, 26, 0, 0, 0, 0, 0), -- Purple Split
  (311, 1041029, 6000, 27, 0, 0, 0, 0, 0), -- Red Split
  (311, 1041030, 6000, 28, 0, 0, 0, 0, 0), -- Black Split
  (311, 1050000, 5400, 29, 0, 0, 0, 0, 0), -- Beige Plain Robe
  (311, 1050001, 5400, 30, 0, 0, 0, 0, 0), -- Blue Plain Robe
  (311, 1050002, 5400, 31, 0, 0, 0, 0, 0), -- Green Plain Robe
  (311, 1050006, 13500, 32, 0, 0, 0, 0, 0), -- Brown Doros Robe
  (311, 1050007, 13500, 33, 0, 0, 0, 0, 0), -- Blue Doros Robe
  (311, 1050008, 13500, 34, 0, 0, 0, 0, 0), -- Yellow Doros Robe
  (311, 1050009, 13500, 35, 0, 0, 0, 0, 0), -- White Doros Robe
  (311, 1051001, 13500, 36, 0, 0, 0, 0, 0), -- Brown Doroness Robe
  (311, 1051002, 13500, 37, 0, 0, 0, 0, 0), -- Purple Doroness Robe
  (311, 1051003, 13500, 38, 0, 0, 0, 0, 0), -- Red Doroness Robe
  (311, 1060006, 1600, 39, 0, 0, 0, 0, 0), -- Blue Training Pants
  (311, 1060007, 1600, 40, 0, 0, 0, 0, 0), -- Brown Training Pants
  (311, 1060018, 4800, 41, 0, 0, 0, 0, 0), -- White Split Pants
  (311, 1060019, 4800, 42, 0, 0, 0, 0, 0), -- Black Split Pants
  (311, 1061005, 1600, 43, 0, 0, 0, 0, 0), -- Black Armine Skirt
  (311, 1061006, 1600, 44, 0, 0, 0, 0, 0), -- Green Armine Skirt
  (311, 1061012, 2400, 45, 0, 0, 0, 0, 0), -- Purple Arianne Skirt
  (311, 1061013, 2400, 46, 0, 0, 0, 0, 0), -- Green Arianne Skirt
  (311, 1061014, 2400, 47, 0, 0, 0, 0, 0), -- Pink Arianne Skirt
  (311, 1061024, 4800, 48, 0, 0, 0, 0, 0), -- White Split Skirt
  (311, 1061015, 2400, 49, 0, 0, 0, 0, 0), -- Yellow Arianne Skirt
  (311, 1061025, 4800, 50, 0, 0, 0, 0, 0), -- Black Split Skirt
  (311, 1072004, 1200, 51, 0, 0, 0, 0, 0), -- Brown Basic Boots
  (311, 1072005, 1200, 52, 0, 0, 0, 0, 0), -- Yellow Basic Boots
  (311, 1072006, 1200, 53, 0, 0, 0, 0, 0), -- Blue Basic Boots
  (311, 1072016, 1800, 54, 0, 0, 0, 0, 0), -- Beige Nitty
  (311, 1072017, 1800, 55, 0, 0, 0, 0, 0), -- Black Nitty
  (311, 1072031, 3600, 56, 0, 0, 0, 0, 0), -- Blue Jewelry Boots
  (311, 1072032, 3600, 57, 0, 0, 0, 0, 0), -- Purple Jewelry Boots
  (311, 1072033, 3600, 58, 0, 0, 0, 0, 0), -- Red Jewelry Boots
  (311, 1072048, 4500, 59, 0, 0, 0, 0, 0), -- Silver Wind Shoes
  (311, 1072049, 4500, 60, 0, 0, 0, 0, 0), -- Yellow Wind Shoes
  (311, 1072050, 4500, 61, 0, 0, 0, 0, 0), -- Black Wind Shoes
  (509, 2000000, 50, 1, 0, 0, 0, 0, 0), -- Red Potion
  (509, 2000001, 150, 2, 0, 0, 0, 0, 0), -- Orange Potion
  (509, 2000002, 350, 3, 0, 0, 0, 0, 0), -- White Potion
  (509, 2000003, 220, 4, 0, 0, 0, 0, 0), -- Blue Potion
  (509, 2002000, 500, 5, 0, 0, 0, 0, 0), -- Warrior Potion
  (509, 2002002, 500, 6, 0, 0, 0, 0, 0), -- Sniper Potion
  (509, 2002004, 500, 7, 0, 0, 0, 0, 0), -- Speed Potion
  (509, 2010001, 20, 8, 0, 0, 0, 0, 0), -- Apple
  (509, 2010003, 80, 9, 0, 0, 0, 0, 0), -- Meat
  (509, 2010004, 50, 10, 0, 0, 0, 0, 0), -- Orange
  (509, 2010005, 150, 11, 0, 0, 0, 0, 0), -- Lemon
  (509, 2120000, 35, 12, 0, 0, 0, 0, 0), -- Pet Food
  (509, 4003010, 1000, 13, 0, 0, 0, 0, 0), -- Black Dye
  (509, 4003011, 1000, 14, 0, 0, 0, 0, 0), -- White Dye
  (509, 4003012, 1000, 15, 0, 0, 0, 0, 0), -- Red Dye
  (509, 4003013, 1000, 16, 0, 0, 0, 0, 0), -- Yellow Dye
  (509, 4003014, 1000, 17, 0, 0, 0, 0, 0), -- Blue Dye
  (509, 2030000, 400, 18, 0, 0, 0, 0, 0), -- Return Scroll - Nearest Town
  (509, 2030003, 500, 19, 0, 0, 0, 0, 0), -- Return Scroll to Perion
  (509, 2060000, 1, 20, 0, 0, 0, 0, 0), -- Arrow for Bow
  (509, 2061000, 1, 21, 0, 0, 0, 0, 0), -- Arrow for Crossbow
  (509, 2070000, 500, 22, 0, 0, 0, 0, 0), -- Subi Throwing-Star
  (509, 2010002, 30, 23, 0, 0, 0, 0, 0), -- Egg
  (508, 1002016, 1200, 1, 0, 0, 0, 0, 0), -- Bronze Koif
  (508, 1002029, 1400, 2, 0, 0, 0, 0, 0), -- Bronze Helmet
  (508, 1002035, 1800, 3, 0, 0, 0, 0, 0), -- Bronze Full Helm
  (508, 1002054, 3600, 4, 0, 0, 0, 0, 0), -- Bronze Football Helmet
  (508, 1002057, 3600, 5, 0, 0, 0, 0, 0), -- Bronze Viking Helm
  (508, 1002078, 3900, 6, 0, 0, 0, 0, 0), -- Steel Sharp Helm
  (508, 1002087, 4500, 7, 0, 0, 0, 0, 0), -- Iron Burgonet Helm
  (508, 1040004, 2000, 8, 0, 0, 0, 0, 0), -- Brown Lolico Armor (M)
  (508, 1040005, 2000, 9, 0, 0, 0, 0, 0), -- Blue Lolico Armor (M)
  (508, 1040015, 3000, 10, 0, 0, 0, 0, 0), -- Brown Corporal (M)
  (508, 1040016, 3000, 11, 0, 0, 0, 0, 0), -- Steel Corporal (M)
  (508, 1040021, 6000, 12, 0, 0, 0, 0, 0), -- Blue Sergeant (M)
  (508, 1040022, 6000, 13, 0, 0, 0, 0, 0), -- Red Sergeant (M)
  (508, 1040030, 7500, 14, 0, 0, 0, 0, 0), -- Silver Master Sergeant (M)
  (508, 1040031, 7500, 15, 0, 0, 0, 0, 0), -- Orihalcon Master Sergeant (M)
  (508, 1040032, 7500, 16, 0, 0, 0, 0, 0), -- Dark Master Sergeant (M)
  (508, 1041005, 2000, 17, 0, 0, 0, 0, 0), -- Orange Lolica Armor (F)
  (508, 1041006, 2000, 18, 0, 0, 0, 0, 0), -- Blueberry Lolica Armor (F)
  (508, 1041025, 6000, 19, 0, 0, 0, 0, 0), -- Red Lamelle (F)
  (508, 1041026, 6000, 20, 0, 0, 0, 0, 0), -- Green Lamelle (F)
  (508, 1041027, 6000, 21, 0, 0, 0, 0, 0), -- Brown Lamelle (F)
  (508, 1041037, 7500, 22, 0, 0, 0, 0, 0), -- Blue Shark (F)
  (508, 1041038, 7500, 23, 0, 0, 0, 0, 0), -- Sky Shark (F)
  (508, 1041039, 7500, 24, 0, 0, 0, 0, 0), -- Red Shark (F)
  (508, 1050003, 10800, 25, 0, 0, 0, 0, 0), -- Blue Kendo Robe (M)
  (508, 1050004, 10800, 26, 0, 0, 0, 0, 0), -- Red Kendo Robe (M)
  (508, 1050005, 10800, 27, 0, 0, 0, 0, 0), -- White Kendo Robe (M)
  (508, 1051000, 5400, 28, 0, 0, 0, 0, 0), -- Steel Fitted Mail (F)
  (508, 1060004, 1600, 29, 0, 0, 0, 0, 0), -- Brown Lolico Pants (M)
  (508, 1060005, 1600, 30, 0, 0, 0, 0, 0), -- Blue Lolico Pants (M)
  (508, 1060012, 2400, 31, 0, 0, 0, 0, 0), -- Brown Corporal Pants (M)
  (508, 1060013, 2400, 32, 0, 0, 0, 0, 0), -- Steel Corporal Pants (M)
  (508, 1060016, 4800, 33, 0, 0, 0, 0, 0), -- Steel Sergeant Kilt (M)
  (508, 1060017, 4800, 34, 0, 0, 0, 0, 0), -- Red Sergeant Kilt (M)
  (508, 1060023, 6000, 35, 0, 0, 0, 0, 0), -- Silver Master Sergeant Kilt (M)
  (508, 1060025, 6000, 36, 0, 0, 0, 0, 0), -- Dark Master Sergeant Kilt (M)
  (508, 1061003, 1600, 37, 0, 0, 0, 0, 0), -- Rookie Pants (F)
  (508, 1061004, 1600, 38, 0, 0, 0, 0, 0), -- Sophia Pants (F)
  (508, 1061021, 4800, 39, 0, 0, 0, 0, 0), -- Red Ramel Skirt (F)
  (508, 1061022, 4800, 40, 0, 0, 0, 0, 0), -- Green Ramel Skirt (F)
  (508, 1061023, 4800, 41, 0, 0, 0, 0, 0), -- Brown Ramel Skirt (F)
  (508, 1061035, 6000, 42, 0, 0, 0, 0, 0), -- Blue Shark Skirt (F)
  (508, 1061036, 6000, 43, 0, 0, 0, 0, 0), -- Sky Shark Skirt (F)
  (508, 1061037, 6000, 44, 0, 0, 0, 0, 0), -- Red Shark Skirt (F)
  (508, 1072014, 1800, 45, 0, 0, 0, 0, 0), -- Bronze Grieves
  (508, 1072015, 1800, 46, 0, 0, 0, 0, 0), -- Steel Grieves
  (508, 1072028, 3600, 47, 0, 0, 0, 0, 0), -- Brown High Boots
  (508, 1072029, 3600, 48, 0, 0, 0, 0, 0), -- Orange High Boots
  (508, 1072030, 3600, 49, 0, 0, 0, 0, 0), -- Blue High Boots
  (508, 1060024, 6000, 50, 0, 0, 0, 0, 0), -- Orihalcon Master Sergeant Kilt (M)
  (507, 1302001, 3000, 1, 0, 0, 0, 0, 0), -- Long Sword
  (507, 1302002, 5000, 2, 0, 0, 0, 0, 0), -- Sabre
  (507, 1302004, 10500, 3, 0, 0, 0, 0, 0), -- Viking Sword
  (507, 1302005, 10500, 4, 0, 0, 0, 0, 0), -- Machete
  (507, 1302006, 13500, 5, 0, 0, 0, 0, 0), -- Eloon
  (507, 1332003, 5000, 6, 0, 0, 0, 0, 0), -- Field Dagger
  (507, 1332005, 10500, 7, 0, 0, 0, 0, 0), -- Coconut Knife
  (507, 1332007, 13500, 8, 0, 0, 0, 0, 0), -- Iron Dagger
  (507, 1312002, 5000, 9, 0, 0, 0, 0, 0), -- Battle Axe
  (507, 1312004, 13500, 10, 0, 0, 0, 0, 0), -- Mithril Axe
  (507, 1322003, 5000, 11, 0, 0, 0, 0, 0), -- Mace
  (507, 1322008, 10500, 12, 0, 0, 0, 0, 0), -- Iron Mace
  (507, 1322011, 13500, 13, 0, 0, 0, 0, 0), -- Fusion Mace
  (507, 1402000, 5000, 14, 0, 0, 0, 0, 0), -- Wooden Sword
  (507, 1402002, 13500, 15, 0, 0, 0, 0, 0), -- Two-Handed Sword
  (507, 1402003, 16500, 16, 0, 0, 0, 0, 0), -- Broadsword
  (507, 1412000, 5000, 17, 0, 0, 0, 0, 0), -- Metal Axe
  (507, 1412001, 13500, 18, 0, 0, 0, 0, 0), -- Iron Axe
  (507, 1412003, 16500, 19, 0, 0, 0, 0, 0), -- Two-Handed Axe
  (507, 1422000, 5000, 20, 0, 0, 0, 0, 0), -- Wooden Mallet
  (507, 1422001, 16500, 21, 0, 0, 0, 0, 0), -- Heavy Mace
  (507, 1422002, 13500, 22, 0, 0, 0, 0, 0), -- Square Hammer
  (507, 1432000, 5000, 23, 0, 0, 0, 0, 0), -- Spear
  (507, 1432001, 7000, 24, 0, 0, 0, 0, 0), -- Fork on a Stick
  (507, 1442000, 5000, 25, 0, 0, 0, 0, 0), -- Pole Arm
  (507, 1442001, 7000, 26, 0, 0, 0, 0, 0), -- Iron Ball
  (507, 1442002, 13500, 27, 0, 0, 0, 0, 0), -- Studded Polearm
  (507, 1092001, 4000, 28, 0, 0, 0, 0, 0), -- Wooden Buckler
  (507, 1092004, 12000, 29, 0, 0, 0, 0, 0), -- Mithril Buckler
  (507, 1092003, 6000, 30, 0, 0, 0, 0, 0), -- Steel Shield
  (507, 1092009, 15000, 31, 0, 0, 0, 0, 0), -- Red Triangular Shield
  (430, 2040320, 40000, 1, 0, 0, 0, 2, 3), -- Earring Evasion Scroll: Lesser
  (430, 2040400, 20000, 2, 0, 0, 0, 2, 5), -- Topwear DEF Scroll: Lesser
  (430, 2040600, 20000, 3, 0, 0, 0, 2, 5), -- Bottomwear DEF Scroll: Lesser
  (430, 2040516, 40000, 4, 0, 0, 0, 2, 7), -- Overall Armor LUK Scroll: Lesser
  (430, 2040512, 40000, 5, 0, 0, 0, 2, 7), -- Overall Armor INT Scroll: Lesser
  (430, 2040800, 100000, 6, 0, 0, 0, 2, 9), -- Gloves Attack Scroll: Lesser
  (430, 2040804, 100000, 7, 0, 0, 0, 2, 9), -- Gloves Magic Attack Scroll: Lesser
  (408, 1302001, 3000, 1, 0, 0, 0, 0, 0), -- Long Sword
  (408, 1322006, 6200, 2, 0, 0, 0, 0, 0), -- Square Shovel
  (408, 1332002, 3000, 3, 0, 0, 0, 0, 0), -- Triangular Zamadar
  (408, 1332003, 5000, 4, 0, 0, 0, 0, 0), -- Field Dagger
  (408, 1332004, 5800, 5, 0, 0, 0, 0, 0), -- Triple-Tipped Zamadar
  (408, 1322009, 11700, 6, 0, 0, 0, 0, 0), -- Pointed Shovel
  (408, 1332005, 10500, 7, 0, 0, 0, 0, 0), -- Coconut Knife
  (408, 1332006, 11700, 8, 0, 0, 0, 0, 0), -- Stinger
  (408, 1332007, 13500, 9, 0, 0, 0, 0, 0), -- Iron Dagger
  (408, 1332008, 14700, 10, 0, 0, 0, 0, 0), -- Forked Dagger
  (408, 1402000, 5000, 11, 0, 0, 0, 0, 0), -- Wooden Sword
  (408, 1412000, 5000, 12, 0, 0, 0, 0, 0), -- Metal Axe
  (408, 1422000, 5000, 13, 0, 0, 0, 0, 0), -- Wooden Mallet
  (408, 1432000, 5000, 14, 0, 0, 0, 0, 0), -- Spear
  (408, 1432001, 7000, 15, 0, 0, 0, 0, 0), -- Fork on a Stick
  (408, 1442000, 5000, 16, 0, 0, 0, 0, 0), -- Pole Arm
  (408, 1472000, 5000, 17, 0, 0, 0, 0, 0), -- Garnier
  (408, 1472001, 7000, 18, 0, 0, 0, 0, 0), -- Steel Titans
  (408, 1472005, 14100, 19, 0, 0, 0, 0, 0), -- Steel Igor
  (408, 1472007, 16500, 20, 0, 0, 0, 0, 0), -- Meba
  (409, 1002012, 1200, 1, 0, 0, 0, 0, 0), -- Red Bandana
  (409, 1002014, 1200, 2, 0, 0, 0, 0, 0), -- Yellow Bandana
  (409, 1002015, 1200, 3, 0, 0, 0, 0, 0), -- Black Bandana
  (409, 1002024, 1200, 4, 0, 0, 0, 0, 0), -- Red Ghetto Beanie
  (409, 1002013, 1200, 5, 0, 0, 0, 0, 0), -- Blue Bandana
  (409, 1002011, 1200, 6, 0, 0, 0, 0, 0), -- White Bandana
  (409, 1002025, 1200, 7, 0, 0, 0, 0, 0), -- Blue Ghetto Beanie
  (409, 1002026, 1200, 8, 0, 0, 0, 0, 0), -- Brown Ghetto Beanie
  (409, 1002027, 1200, 9, 0, 0, 0, 0, 0), -- Black Ghetto Beanie
  (409, 1002028, 1200, 10, 0, 0, 0, 0, 0), -- Green Ghetto Beanie
  (409, 1002033, 1900, 11, 0, 0, 0, 0, 0), -- Yellow Metal Gear
  (409, 1002048, 1900, 12, 0, 0, 0, 0, 0), -- Red Thief Hood
  (409, 1002049, 1900, 13, 0, 0, 0, 0, 0), -- Green Thief Hood
  (409, 1002050, 1900, 14, 0, 0, 0, 0, 0), -- Blue Thief Hood
  (409, 1002051, 1900, 15, 0, 0, 0, 0, 0), -- Yellow Thief Hood
  (409, 1002052, 1900, 16, 0, 0, 0, 0, 0), -- Black Thief Hood
  (409, 1002068, 3600, 17, 0, 0, 0, 0, 0), -- Red Loosecap
  (409, 1002069, 3600, 18, 0, 0, 0, 0, 0), -- Black Loosecap
  (409, 1002070, 3600, 19, 0, 0, 0, 0, 0), -- Blue Loosecap
  (409, 1002071, 3600, 20, 0, 0, 0, 0, 0), -- Brown Loosecap
  (409, 1002072, 3600, 21, 0, 0, 0, 0, 0), -- Green Loosecap
  (409, 1002095, 4500, 22, 0, 0, 0, 0, 0), -- Red Tiberian
  (409, 1002096, 4500, 23, 0, 0, 0, 0, 0), -- Dark Tiberian
  (409, 1002097, 4500, 24, 0, 0, 0, 0, 0), -- Blue Tiberian
  (409, 1002098, 4500, 25, 0, 0, 0, 0, 0), -- Brown Tiberian
  (409, 1002099, 4500, 26, 0, 0, 0, 0, 0), -- Green Tiberian
  (409, 1040010, 2000, 27, 0, 0, 0, 0, 0), -- Red Cloth Vest
  (409, 1040011, 2000, 28, 0, 0, 0, 0, 0), -- Blue Cloth Vest
  (409, 1040012, 2000, 29, 0, 0, 0, 0, 0), -- Black Cloth Vest
  (409, 1040019, 3000, 30, 0, 0, 0, 0, 0), -- Blue Nightshift
  (409, 1040020, 3000, 31, 0, 0, 0, 0, 0), -- Dark Nightshift
  (409, 1040027, 6000, 32, 0, 0, 0, 0, 0), -- Red Pao
  (409, 1040028, 6000, 33, 0, 0, 0, 0, 0), -- Blue Pao
  (409, 1040029, 6000, 34, 0, 0, 0, 0, 0), -- Black Pao
  (409, 1040037, 7500, 35, 0, 0, 0, 0, 0), -- Brown Sneak
  (409, 1040038, 7500, 36, 0, 0, 0, 0, 0), -- Blue Sneak
  (409, 1040039, 7500, 37, 0, 0, 0, 0, 0), -- Black Sneak
  (409, 1041023, 3000, 38, 0, 0, 0, 0, 0), -- Red Nightshift
  (409, 1041024, 3000, 39, 0, 0, 0, 0, 0), -- Brown Nightshift
  (409, 1041034, 6000, 40, 0, 0, 0, 0, 0), -- Red Qi Pao
  (409, 1041035, 6000, 41, 0, 0, 0, 0, 0), -- Pink Qi Pao
  (409, 1041044, 7500, 42, 0, 0, 0, 0, 0), -- Blood Sneak
  (409, 1041045, 7500, 43, 0, 0, 0, 0, 0), -- Sky Sneak
  (409, 1041046, 7500, 44, 0, 0, 0, 0, 0), -- Gold Sneak
  (409, 1041036, 6000, 45, 0, 0, 0, 0, 0), -- Blue Qi Pao
  (409, 1041047, 7500, 46, 0, 0, 0, 0, 0), -- Dark Sneak
  (409, 1060008, 1600, 47, 0, 0, 0, 0, 0), -- Red Cloth Pants
  (409, 1060009, 1600, 48, 0, 0, 0, 0, 0), -- Blue Cloth Pants
  (409, 1060010, 1600, 49, 0, 0, 0, 0, 0), -- Black Cloth Pants
  (409, 1060014, 2400, 50, 0, 0, 0, 0, 0), -- Blue Nightshift Pants
  (409, 1060015, 2400, 51, 0, 0, 0, 0, 0), -- Dark Nightshift Pants
  (409, 1060020, 4800, 52, 0, 0, 0, 0, 0), -- Red Pao Bottom
  (409, 1060021, 4800, 53, 0, 0, 0, 0, 0), -- Blue Pao Bottom
  (409, 1060022, 4800, 54, 0, 0, 0, 0, 0), -- Black Pao Bottom
  (409, 1060026, 6000, 55, 0, 0, 0, 0, 0), -- Brown Sneak Pants
  (409, 1060027, 6000, 56, 0, 0, 0, 0, 0), -- Dark Brown Sneak Pants
  (409, 1060028, 6000, 57, 0, 0, 0, 0, 0), -- Black Sneak Pants
  (409, 1060029, 6240, 58, 0, 0, 0, 0, 0), -- Warfare Pants
  (409, 1061019, 2400, 59, 0, 0, 0, 0, 0), -- Red Nightshift Pants
  (409, 1061020, 2400, 60, 0, 0, 0, 0, 0), -- Brown Nightshift Pants
  (409, 1061029, 4800, 61, 0, 0, 0, 0, 0), -- Red Qi Pao Pants
  (409, 1061030, 4800, 62, 0, 0, 0, 0, 0), -- Blue Qi Pao Pants
  (409, 1061031, 4800, 63, 0, 0, 0, 0, 0), -- Purple Qi Pao Pants
  (409, 1061032, 5280, 64, 0, 0, 0, 0, 0), -- Red Qi Pao Skirt
  (409, 1061033, 5280, 65, 0, 0, 0, 0, 0), -- Blue Qi Pao Skirt
  (409, 1061034, 5280, 66, 0, 0, 0, 0, 0), -- Purple Qi Pao Skirt
  (409, 1061038, 6000, 67, 0, 0, 0, 0, 0), -- Blood Sneak Pants
  (409, 1061039, 6000, 68, 0, 0, 0, 0, 0), -- Sky Sneak Pants
  (409, 1061040, 6000, 69, 0, 0, 0, 0, 0), -- Gold Sneak Pants
  (409, 1061041, 6000, 70, 0, 0, 0, 0, 0), -- Dark Sneak Pants
  (409, 1072011, 1980, 71, 0, 0, 0, 0, 0), -- White Gomushin
  (409, 1072012, 1980, 72, 0, 0, 0, 0, 0), -- Black Gomushin
  (409, 1072013, 1980, 73, 0, 0, 0, 0, 0), -- Smelly Gomushin
  (409, 1072009, 1200, 74, 0, 0, 0, 0, 0), -- Blue Gidder Shoes
  (409, 1072010, 1200, 75, 0, 0, 0, 0, 0), -- Brown Gidder Shoes
  (409, 1072021, 1800, 76, 0, 0, 0, 0, 0), -- Red Ninja Sandals
  (409, 1072022, 1800, 77, 0, 0, 0, 0, 0), -- Yellow Ninja Sandals
  (409, 1072023, 1800, 78, 0, 0, 0, 0, 0), -- Blue Ninja Sandals
  (409, 1072024, 1800, 79, 0, 0, 0, 0, 0), -- White Ninja Sandals
  (409, 1072038, 3600, 80, 0, 0, 0, 0, 0), -- Red Enamel Boots
  (409, 1072039, 3600, 81, 0, 0, 0, 0, 0), -- Blue Enamel Boots
  (409, 1072040, 3600, 82, 0, 0, 0, 0, 0), -- Black Enamel Boots
  (409, 1041011, 2000, 83, 0, 0, 0, 0, 0), -- Red Cloth Vest
  (409, 1041012, 2000, 84, 0, 0, 0, 0, 0), -- Blue Cloth Vest
  (409, 1041013, 2000, 85, 0, 0, 0, 0, 0), -- Black Cloth Vest
  (409, 1061009, 1600, 86, 0, 0, 0, 0, 0), -- Red Cloth Pants
  (409, 1061010, 1600, 87, 0, 0, 0, 0, 0), -- Blue Cloth Pants
  (409, 1061011, 1600, 88, 0, 0, 0, 0, 0), -- Black Cloth Pants
  (410, 2000000, 50, 1, 0, 0, 0, 0, 0), -- Red Potion
  (410, 2000001, 150, 2, 0, 0, 0, 0, 0), -- Orange Potion
  (410, 2000002, 350, 3, 0, 0, 0, 0, 0), -- White Potion
  (410, 2002000, 500, 4, 0, 0, 2, 0, 0), -- Warrior Potion
  (410, 2002003, 500, 5, 0, 0, 2, 0, 0), -- Dexterity Potion
  (410, 2000003, 220, 6, 0, 0, 0, 0, 0), -- Blue Potion
  (410, 2002004, 500, 7, 0, 0, 2, 0, 0), -- Speed Potion
  (410, 2010001, 20, 8, 0, 0, 0, 0, 0), -- Apple
  (410, 2010003, 80, 9, 0, 0, 0, 0, 0), -- Meat
  (410, 2010004, 50, 10, 0, 0, 0, 0, 0), -- Orange
  (410, 2010005, 150, 11, 0, 0, 0, 0, 0), -- Lemon
  (410, 2120000, 35, 12, 0, 0, 2, 0, 0), -- Pet Food
  (410, 4003010, 1000, 13, 0, 0, 0, 0, 0), -- Black Dye
  (410, 4003011, 1000, 14, 0, 0, 0, 0, 0), -- White Dye
  (410, 4003012, 1000, 15, 0, 0, 0, 0, 0), -- Red Dye
  (410, 4003013, 1000, 16, 0, 0, 0, 0, 0), -- Yellow Dye
  (410, 4003014, 1000, 17, 0, 0, 0, 0, 0), -- Blue Dye
  (410, 2030000, 400, 18, 0, 0, 2, 0, 0), -- Return Scroll - Nearest Town
  (410, 2030005, 500, 19, 0, 0, 2, 0, 0), -- Return Scroll to Kerning City
  (410, 2060000, 1, 20, 0, 0, 0, 0, 0), -- Arrow for Bow
  (410, 2061000, 1, 21, 0, 0, 0, 0, 0), -- Arrow for Crossbow
  (410, 2070000, 500, 22, 0, 0, 0, 0, 0), -- Subi Throwing-Star
  (410, 2010002, 30, 23, 0, 0, 0, 0, 0), -- Egg
  (428, 2020001, 60, 1, 0, 0, 0, 0, 0), -- Fried Chicken
  (428, 2020007, 180, 2, 0, 0, 0, 0, 0), -- Dried Squid
  (428, 2020000, 220, 3, 0, 0, 0, 2, 2), -- Salad
  (428, 2020003, 252, 4, 0, 0, 0, 2, 4), -- Pizza
  (428, 2020004, 350, 5, 0, 0, 0, 2, 5), -- Hamburger
  (428, 2020019, 480, 6, 0, 0, 0, 2, 6), -- Andre's Seafood Soup
  (428, 2210006, 500, 7, 0, 0, 0, 2, 10), -- Ribbon Pig Daydream
  (428, 2020009, 540, 8, 0, 0, 0, 2, 6), -- Orange Juice
  (428, 2002012, 600, 9, 0, 0, 0, 0, 0), -- Supreme Dexterity Potion
  (428, 2002014, 750, 10, 0, 0, 0, 2, 3), -- Destructive Potion
  (428, 2020008, 800, 11, 0, 0, 0, 2, 7), -- Fat Sausage
  (428, 2070001, 1000, 12, 0, 0, 0, 2, 3), -- Wolbi Throwing Stars
  (428, 2022003, 1000, 13, 0, 0, 0, 2, 8), -- Unagi
  (428, 2020010, 1260, 14, 0, 0, 0, 2, 9), -- Grape Juice
  (428, 2000004, 3000, 15, 0, 0, 0, 2, 10), -- Elixir
  (428, 2030010, 300, 16, 0, 0, 0, 2, 2), -- Return Scroll to My Home
  (428, 2190002, 1000, 17, 0, 0, 0, 2, 2), -- Lie Detector Test (Alt 2)
  (429, 3020002, 10000, 1, 0, 0, 0, 2, 2), -- Rusty Safe
  (429, 3000026, 500, 2, 0, 0, 0, 2, 2), -- Metal Window with Curtains
  (429, 3000027, 500, 3, 0, 0, 0, 2, 2), -- Metal Window
  (429, 3000030, 500, 4, 0, 0, 0, 2, 2), -- Metal Bookshelf
  (429, 3000033, 500, 5, 0, 0, 0, 2, 2), -- Wooden Bench
  (429, 3000035, 500, 6, 0, 0, 0, 2, 2), -- Metal Scale
  (429, 3000036, 500, 7, 0, 0, 0, 2, 2), -- Small Potted Vine
  (429, 3000037, 500, 8, 0, 0, 0, 2, 2), -- Kerning City Street Sign
  (429, 3000038, 500, 9, 0, 0, 0, 2, 2), -- No Smoking Sign
  (429, 3000039, 500, 10, 0, 0, 0, 2, 2), -- Fire Extinguisher
  (429, 3000040, 500, 11, 0, 0, 0, 2, 2), -- Exit Sign
  (429, 3000045, 500, 12, 0, 0, 0, 2, 2), -- Fire Hydrant
  (429, 3000046, 500, 13, 0, 0, 0, 2, 2), -- Metal Trash Can
  (429, 3000047, 500, 14, 0, 0, 0, 2, 2), -- Steel Drum
  (429, 3000048, 500, 15, 0, 0, 0, 2, 2), -- Brick Pile
  (429, 3000049, 500, 16, 0, 0, 0, 2, 2), -- No Biking Sign
  (429, 3000051, 500, 17, 0, 0, 0, 2, 2), -- Small Barbed Wire Garden Plot
  (429, 3000034, 5000, 18, 0, 0, 0, 2, 3), -- Purple Barstool
  (429, 3000050, 10000, 19, 0, 0, 0, 2, 3), -- Little Bug
  (429, 3040000, 300000, 20, 0, 0, 0, 2, 4), -- Straw Training Dummy
  (429, 3000042, 100000, 21, 0, 0, 0, 2, 5), -- Kerning City Table
  (429, 3010010, 500000, 22, 0, 0, 0, 2, 7), -- Kerning City Resident's Chair
  (429, 3000043, 500000, 23, 0, 0, 0, 2, 9), -- Kerning City Flag
  (429, 3000044, 1000000, 24, 0, 0, 0, 2, 10), -- Portrait of the Dark Lord
  (800, 2000000, 50, 1, 0, 0, 0, 0, 0), -- Red Potion
  (800, 2000001, 150, 2, 0, 0, 0, 0, 0), -- Orange Potion
  (800, 2000002, 350, 3, 0, 0, 0, 0, 0), -- White Potion
  (800, 2000003, 220, 4, 0, 0, 0, 0, 0), -- Blue Potion
  (800, 2010001, 20, 5, 0, 0, 0, 0, 0), -- Apple
  (800, 2010002, 30, 6, 0, 0, 0, 0, 0), -- Egg
  (800, 2020001, 60, 7, 0, 0, 0, 0, 0), -- Fried Chicken
  (800, 2010003, 80, 8, 0, 0, 0, 0, 0), -- Meat
  (800, 2020005, 180, 9, 0, 0, 0, 0, 0), -- Hot Dog
  (800, 2020003, 252, 10, 0, 0, 0, 0, 0), -- Pizza
  (800, 2020004, 350, 11, 0, 0, 0, 0, 0), -- Hamburger
  (800, 2020006, 480, 12, 0, 0, 0, 0, 0), -- Hot Dog Supreme
  (800, 2022003, 1000, 13, 0, 0, 0, 0, 0), -- Unagi
  (800, 2020012, 1500, 14, 0, 0, 0, 0, 0), -- Ice Cream Pop
  (800, 2010004, 50, 15, 0, 0, 0, 0, 0), -- Orange
  (800, 2010005, 150, 16, 0, 0, 0, 0, 0), -- Lemon
  (800, 2020000, 220, 17, 0, 0, 0, 0, 0), -- Salad
  (800, 2022000, 1120, 18, 0, 0, 0, 0, 0), -- Pure Water
  (800, 2020013, 2250, 19, 0, 0, 0, 0, 0), -- Red Bean Sundae
  (800, 2020002, 150, 20, 0, 0, 0, 0, 0), -- Cake
  (800, 2010006, 1920, 21, 0, 0, 0, 0, 0), -- Watermelon
  (800, 2120000, 40, 22, 0, 0, 0, 0, 0), -- Pet Food
  (800, 2060000, 1, 23, 0, 0, 0, 0, 0), -- Arrow for Bow
  (800, 2061000, 1, 24, 0, 0, 0, 0, 0), -- Arrow for Crossbow
  (800, 2070000, 500, 25, 0, 0, 0, 0, 0), -- Subi Throwing-Stars
  (607, 2000000, 50, 1, 0, 0, 0, 0, 0), -- Red Potion
  (607, 2000001, 150, 2, 0, 0, 0, 0, 0), -- Orange Potion
  (607, 2000002, 350, 3, 0, 0, 0, 0, 0), -- White Potion
  (607, 2000003, 220, 4, 0, 0, 0, 0, 0), -- Blue Potion
  (607, 2010001, 20, 5, 0, 0, 0, 0, 0), -- Apple
  (607, 2010003, 80, 6, 0, 0, 0, 0, 0), -- Meat
  (607, 2010004, 50, 7, 0, 0, 0, 0, 0), -- Orange
  (607, 2010005, 150, 8, 0, 0, 0, 0, 0), -- Lemon
  (607, 2022000, 1120, 9, 0, 0, 0, 0, 0), -- Pure Water
  (607, 2022003, 1000, 10, 0, 0, 0, 0, 0), -- Unagi
  (607, 2030000, 400, 11, 0, 0, 0, 0, 0), -- Return Scroll - Nearest Town
  (607, 2030006, 600, 12, 0, 0, 0, 0, 0), -- Return Scroll to Sleepywood
  (607, 2060000, 1, 13, 0, 0, 0, 0, 0), -- Arrow for Bow
  (607, 2061000, 1, 14, 0, 0, 0, 0, 0), -- Arrow for Crossbow
  (607, 2070000, 500, 15, 0, 0, 0, 0, 0), -- Subi Throwing-Stars
  (607, 2010002, 30, 16, 0, 0, 0, 0, 0), -- Egg
  (614, 2020001, 60, 1, 0, 0, 0, 0, 0), -- Fried Chicken
  (614, 2020005, 180, 2, 0, 0, 0, 0, 0), -- Hot Dog
  (614, 2020003, 252, 3, 0, 0, 0, 0, 0), -- Pizza
  (614, 2020004, 350, 4, 0, 0, 0, 0, 0), -- Hamburger
  (614, 2020006, 480, 5, 0, 0, 0, 0, 0), -- Hot Dog Supreme
  (614, 2022003, 1000, 6, 0, 0, 0, 0, 0), -- Unagi
  (614, 2020000, 220, 7, 0, 0, 0, 0, 0), -- Salad
  (614, 2022000, 1120, 8, 0, 0, 0, 0, 0), -- Pure Water
  (614, 2030000, 400, 9, 0, 0, 0, 0, 0), -- Return Scroll - Nearest Town
  (614, 2020002, 150, 10, 0, 0, 0, 0, 0), -- Cake
  (614, 2060000, 2, 11, 0, 0, 0, 0, 0), -- Arrow for Bow
  (614, 2061000, 2, 12, 0, 0, 0, 0, 0), -- Arrow for Crossbow
  (614, 2070000, 500, 13, 0, 0, 0, 0, 0), -- Subi Throwing Stars
  (700, 2000000, 50, 1, 0, 0, 0, 0, 0), -- Red Potion
  (700, 2000001, 150, 2, 0, 0, 0, 0, 0), -- Orange Potion
  (700, 2000002, 350, 3, 0, 0, 0, 0, 0), -- White Potion
  (700, 2000003, 220, 4, 0, 0, 0, 0, 0), -- Blue Potion
  (700, 2010005, 150, 5, 0, 0, 0, 0, 0), -- Lemon
  (700, 2022003, 1000, 6, 0, 0, 0, 0, 0), -- Unagi
  (700, 2020009, 540, 7, 0, 0, 0, 0, 0), -- Orange Juice
  (700, 2020010, 1260, 8, 0, 0, 0, 0, 0), -- Grape Juice
  (700, 2030000, 400, 9, 0, 0, 0, 0, 0), -- Return Scroll - Nearest Town
  (700, 2030007, 800, 10, 0, 0, 0, 0, 0), -- Return Scroll to Forgotten Hollow
  (700, 2060000, 1, 11, 0, 0, 0, 0, 0), -- Arrow for Bow
  (700, 2061000, 1, 12, 0, 0, 0, 0, 0), -- Arrow for Crossbow
  (700, 2070000, 500, 13, 0, 0, 0, 0, 0), -- Subi Throwing-Stars
  (707, 2430001, 5000, 1, 0, 0, 0, 0, 0), -- Nyroth's Mystery Deco Box
  (716, 2000002, 350, 1, 0, 0, 0, 0, 0), -- White Potion
  (716, 2000003, 220, 2, 0, 0, 0, 0, 0), -- Blue Potion
  (716, 2000009, 560, 3, 0, 0, 0, 0, 0), -- Hollow Extract
  (716, 2000010, 1000, 4, 0, 0, 0, 0, 0), -- Sylka's Brew
  (709, 1040040, 12000, 1, 0, 0, 0, 0, 0), -- Red Hwarang Shirt
  (709, 1040041, 12000, 2, 0, 0, 0, 0, 0), -- Green Hwarang Shirt
  (709, 1050011, 21600, 3, 0, 0, 0, 0, 0), -- Black Dragon Robe
  (709, 1051008, 21600, 4, 0, 0, 0, 0, 0), -- Yellow Engrit
  (709, 1060030, 9600, 5, 0, 0, 0, 0, 0), -- Red Martial Arts Pants
  (709, 1060031, 9600, 6, 0, 0, 0, 0, 0), -- Brown Martial Arts Pants
  (709, 1060032, 9600, 7, 0, 0, 0, 0, 0), -- Black Martial Arts Pants
  (709, 1060033, 9600, 8, 0, 0, 0, 0, 0), -- White Martial Arts Pants
  (709, 1041048, 12000, 9, 0, 0, 0, 0, 0), -- Blue Fairy Top
  (709, 1041049, 12000, 10, 0, 0, 0, 0, 0), -- Green Fairy Top
  (709, 1050012, 21600, 11, 0, 0, 0, 0, 0), -- Blue Wizard Robe
  (709, 1050015, 21600, 12, 0, 0, 0, 0, 0), -- Green Wizard Robe
  (709, 1061042, 9600, 13, 0, 0, 0, 0, 0), -- Blue Fairy Skirt
  (709, 1061043, 9600, 14, 0, 0, 0, 0, 0), -- Green Fairy Skirt
  (709, 1040042, 12000, 15, 0, 0, 0, 0, 0), -- Green Hunter's Armor
  (709, 1040045, 12000, 16, 0, 0, 0, 0, 0), -- Dark Hunter's Armor
  (709, 1041051, 12000, 17, 0, 0, 0, 0, 0), -- Green Huntress Armor
  (709, 1041052, 12000, 18, 0, 0, 0, 0, 0), -- Black Huntress Armor
  (709, 1060034, 9600, 19, 0, 0, 0, 0, 0), -- Green Hunter's Pants
  (709, 1060037, 9600, 20, 0, 0, 0, 0, 0), -- Dark Hunter's Pants
  (709, 1061045, 9600, 21, 0, 0, 0, 0, 0), -- Green Huntress Pants
  (709, 1061046, 9600, 22, 0, 0, 0, 0, 0), -- Black Huntress Pants
  (709, 1040047, 12000, 23, 0, 0, 0, 0, 0), -- Dark Silver Stealer
  (709, 1040048, 12000, 24, 0, 0, 0, 0, 0), -- Red Gold Stealer
  (709, 1041053, 12000, 25, 0, 0, 0, 0, 0), -- Red Steal
  (709, 1041056, 12000, 26, 0, 0, 0, 0, 0), -- Black Steal
  (709, 1060040, 9600, 27, 0, 0, 0, 0, 0), -- Red / Gold Stealer Pants
  (709, 1060041, 9600, 28, 0, 0, 0, 0, 0), -- Silver / Black Stealer Pants
  (709, 1061048, 9600, 29, 0, 0, 0, 0, 0), -- Red Steal Pants
  (709, 1061051, 9600, 30, 0, 0, 0, 0, 0), -- Black Steal Pants
  (416, 2040000, 20000, 1, 0, 0, 0, 0, 0), -- Hat Accuracy Scroll: Lesser
  (416, 2040004, 20000, 2, 0, 0, 0, 0, 0), -- Hat HP Scroll: Lesser
  (416, 2040008, 20000, 3, 0, 0, 0, 0, 0), -- Hat MP Scroll: Lesser
  (416, 2040400, 20000, 4, 0, 0, 0, 0, 0), -- Topwear DEF Scroll: Lesser
  (416, 2040500, 40000, 5, 0, 0, 0, 0, 0), -- Overall Armor DEF Scroll: Lesser
  (416, 2040600, 20000, 6, 0, 0, 0, 0, 0), -- Bottomwear DEF Scroll: Lesser
  (416, 2040708, 40000, 7, 0, 0, 0, 0, 0), -- Shoes Evasion Scroll: Lesser
  (416, 2040900, 20000, 8, 0, 0, 0, 0, 0), -- Shield DEF Scroll: Lesser
  (416, 2041000, 40000, 9, 0, 0, 0, 0, 0), -- Cape Weapon Def. Scroll: Lesser
  (416, 2041004, 40000, 10, 0, 0, 0, 0, 0), -- Cape Magic Def. Scroll: Lesser
  (416, 2041024, 40000, 11, 0, 0, 0, 0, 0), -- Cape Accuracy Scroll: Lesser
  (318, 2043000, 30000, 1, 0, 0, 0, 0, 0), -- One-Handed Sword Attack Scroll: Lesser
  (318, 2043100, 30000, 2, 0, 0, 0, 0, 0), -- One-Handed Axe Attack Scroll: Lesser
  (318, 2043200, 30000, 3, 0, 0, 0, 0, 0), -- One-Handed Blunt Weapon Attack Scroll: Lesser
  (318, 2043300, 30000, 4, 0, 0, 0, 0, 0), -- Dagger Attack Scroll: Lesser
  (318, 2043700, 60000, 5, 0, 0, 0, 0, 0), -- Wand Magic Attack Scroll: Lesser
  (318, 2043800, 60000, 6, 0, 0, 0, 0, 0), -- Staff Magic Attack Scroll: Lesser
  (318, 2044000, 60000, 7, 0, 0, 0, 0, 0), -- Two-handed Sword Attack Scroll: Lesser
  (318, 2044100, 60000, 8, 0, 0, 0, 0, 0), -- Two-handed Axe Attack Scroll: Lesser
  (318, 2044200, 60000, 9, 0, 0, 0, 0, 0), -- Two-handed Blunt Weapon Attack Scroll: Lesser
  (318, 2044300, 60000, 10, 0, 0, 0, 0, 0), -- Spear Attack Scroll: Lesser
  (318, 2044400, 60000, 11, 0, 0, 0, 0, 0), -- Polearm Attack Scroll: Lesser
  (318, 2044500, 60000, 12, 0, 0, 0, 0, 0), -- Bow Attack Scroll: Lesser
  (318, 2044600, 60000, 13, 0, 0, 0, 0, 0), -- Crossbow Attack Scroll: Lesser
  (318, 2044700, 60000, 14, 0, 0, 0, 0, 0), -- Claw Attack Scroll: Lesser
  (1025, 2043000, 25000, 1, 0, 0, 0, 0, 0), -- One-Handed Sword Attack Scroll: Lesser
  (1025, 2043100, 25000, 2, 0, 0, 0, 0, 0), -- One-Handed Axe Attack Scroll: Lesser
  (1025, 2043200, 25000, 3, 0, 0, 0, 0, 0), -- One-Handed Blunt Weapon Attack Scroll: Lesser
  (1025, 2043300, 25000, 4, 0, 0, 0, 0, 0), -- Dagger Attack Scroll: Lesser
  (1025, 2043700, 25000, 5, 0, 0, 0, 0, 0), -- Wand Magic Attack Scroll: Lesser
  (1025, 2043800, 25000, 6, 0, 0, 0, 0, 0), -- Staff Magic Attack Scroll: Lesser
  (1025, 2044000, 50000, 7, 0, 0, 0, 0, 0), -- Two-handed Sword Attack Scroll: Lesser
  (1025, 2044100, 50000, 8, 0, 0, 0, 0, 0), -- Two-handed Axe Attack Scroll: Lesser
  (1025, 2044200, 50000, 9, 0, 0, 0, 0, 0), -- Two-handed Blunt Weapon Attack Scroll: Lesser
  (1025, 2044300, 50000, 10, 0, 0, 0, 0, 0), -- Spear Attack Scroll: Lesser
  (1025, 2044400, 50000, 11, 0, 0, 0, 0, 0), -- Polearm Attack Scroll: Lesser
  (1025, 2044500, 50000, 12, 0, 0, 0, 0, 0), -- Bow Attack Scroll: Lesser
  (1025, 2044600, 50000, 13, 0, 0, 0, 0, 0), -- Crossbow Attack Scroll: Lesser
  (1025, 2044700, 50000, 14, 0, 0, 0, 0, 0), -- Claw Attack Scroll: Lesser
  (1014, 2000000, 50, 1, 0, 0, 0, 0, 0), -- Red Potion
  (1014, 2000001, 150, 2, 0, 0, 0, 0, 0), -- Orange Potion
  (1014, 2000002, 350, 3, 0, 0, 0, 0, 0), -- White Potion
  (1014, 2000003, 220, 4, 0, 0, 0, 0, 0), -- Blue Potion
  (1014, 2002000, 500, 5, 0, 0, 0, 0, 0), -- Warrior Potion
  (1014, 2002001, 500, 6, 0, 0, 0, 0, 0), -- Magic Potion
  (1014, 2002002, 500, 7, 0, 0, 0, 0, 0), -- Sniper Potion
  (1014, 2002003, 500, 8, 0, 0, 0, 0, 0), -- Dexterity Potion
  (1014, 2002004, 500, 9, 0, 0, 0, 0, 0), -- Speed Potion
  (1014, 2010001, 20, 10, 0, 0, 0, 0, 0), -- Apple
  (1014, 2010002, 30, 11, 0, 0, 0, 0, 0), -- Egg
  (1014, 2010003, 80, 12, 0, 0, 0, 0, 0), -- Meat
  (1014, 2010004, 50, 13, 0, 0, 0, 0, 0), -- Orange
  (1014, 2010005, 150, 14, 0, 0, 0, 0, 0), -- Lemon
  (1014, 2120000, 35, 15, 0, 0, 0, 0, 0), -- Pet Food
  (1014, 4003010, 1000, 16, 0, 0, 0, 0, 0), -- Black Dye
  (1014, 4003011, 1000, 17, 0, 0, 0, 0, 0), -- White Dye
  (1014, 4003012, 1000, 18, 0, 0, 0, 0, 0), -- Red Dye
  (1014, 4003013, 1000, 19, 0, 0, 0, 0, 0), -- Yellow Dye
  (1014, 4003014, 1000, 20, 0, 0, 0, 0, 0), -- Blue Dye
  (1014, 2030000, 400, 21, 0, 0, 0, 0, 0), -- Return Scroll - Nearest Town
  (1014, 2030008, 1000, 22, 0, 0, 0, 0, 0), -- Return Scroll to Orbis
  (1014, 2060000, 1, 23, 0, 0, 0, 0, 0), -- Arrows for Bows
  (1014, 2061000, 1, 24, 0, 0, 0, 0, 0), -- Arrows for Crossbows
  (1014, 2070000, 500, 25, 0, 0, 0, 0, 0), -- Subi Throwing Stars
  (1012, 1302006, 13500, 1, 0, 0, 0, 0, 0), -- Eloon
  (1012, 1302008, 22000, 2, 0, 0, 0, 0, 0), -- Gladius
  (1012, 1312004, 13500, 3, 0, 0, 0, 0, 0), -- Mithril Axe
  (1012, 1312005, 22000, 4, 0, 0, 0, 0, 0), -- Fireman's Axe
  (1012, 1322011, 13500, 5, 0, 0, 0, 0, 0), -- Fusion Mace
  (1012, 1322013, 22000, 6, 0, 0, 0, 0, 0), -- War Hammer
  (1012, 1332007, 13500, 7, 0, 0, 0, 0, 0), -- Iron Dagger
  (1012, 1332010, 22000, 8, 0, 0, 0, 0, 0), -- Reef Claw
  (1012, 1332009, 22000, 9, 0, 0, 0, 0, 0), -- Cass
  (1012, 1382004, 13500, 10, 0, 0, 0, 0, 0), -- Wizard Staff
  (1012, 1372003, 13500, 11, 0, 0, 0, 0, 0), -- Ice Wand
  (1012, 1372004, 22000, 12, 0, 0, 0, 0, 0), -- Mithril Wand
  (1012, 1402003, 16500, 13, 0, 0, 0, 0, 0), -- Broadsword
  (1012, 1402005, 26000, 14, 0, 0, 0, 0, 0), -- Scimitar
  (1012, 1412003, 16500, 15, 0, 0, 0, 0, 0), -- Two-Handed Axe
  (1012, 1412004, 26000, 16, 0, 0, 0, 0, 0), -- Blue Axe
  (1012, 1422004, 26000, 17, 0, 0, 0, 0, 0), -- Mithril Maul
  (1012, 1432003, 26000, 18, 0, 0, 0, 0, 0), -- Forked Spear
  (1012, 1442004, 26000, 19, 0, 0, 0, 0, 0), -- Mithril Pole Arm
  (1012, 1452003, 16500, 20, 0, 0, 0, 0, 0), -- Battle Bow
  (1012, 1452004, 26000, 21, 0, 0, 0, 0, 0), -- Ryden
  (1012, 1462003, 16500, 22, 0, 0, 0, 0, 0), -- Mountain Crossbow
  (1012, 1462004, 26000, 23, 0, 0, 0, 0, 0), -- Eagle Crow
  (1012, 1472007, 16500, 24, 0, 0, 0, 0, 0), -- Meba
  (1012, 1472008, 26000, 25, 0, 0, 0, 0, 0), -- Steel Guards
  (1012, 1092009, 15000, 26, 0, 0, 0, 0, 0), -- Red Triangular Shield
  (1012, 1092010, 18000, 27, 0, 0, 0, 0, 0), -- Red Cross Shield
  (1013, 1002087, 4500, 1, 0, 0, 0, 0, 0), -- Iron Burgonet Helm
  (1013, 1002104, 7200, 2, 0, 0, 0, 0, 0), -- Jousting Helmet
  (1013, 1040031, 7500, 3, 0, 0, 0, 0, 0), -- Orihalcon Master Sergeant
  (1013, 1040040, 12000, 4, 0, 0, 0, 0, 0), -- Red Hwarang Shirt
  (1013, 1041039, 7500, 5, 0, 0, 0, 0, 0), -- Red Shark
  (1013, 1060024, 6000, 6, 0, 0, 0, 0, 0), -- Orihalcon Master Sergeant Kilt
  (1013, 1060031, 9600, 7, 0, 0, 0, 0, 0), -- Brown Martial Arts Pants
  (1013, 1061037, 6000, 8, 0, 0, 0, 0, 0), -- Red Shark Skirt
  (1013, 1051006, 21600, 9, 0, 0, 0, 0, 0), -- Red Engrit
  (1013, 1002108, 7200, 10, 0, 0, 0, 0, 0), -- Black Jester
  (1013, 1050007, 13500, 11, 0, 0, 0, 0, 0), -- Blue Doros Robe
  (1013, 1050013, 21600, 12, 0, 0, 0, 0, 0), -- White Wizard Robe
  (1013, 1051001, 13500, 13, 0, 0, 0, 0, 0), -- Brown Doroness Robe
  (1013, 1041050, 12000, 14, 0, 0, 0, 0, 0), -- Purple Fairy Top
  (1013, 1061044, 9600, 15, 0, 0, 0, 0, 0), -- Purple Fairy Skirt
  (1013, 1002090, 4500, 16, 0, 0, 0, 0, 0), -- Green Hunter
  (1013, 1002111, 7200, 17, 0, 0, 0, 0, 0), -- Brown Hawkeye
  (1013, 1040033, 7500, 18, 0, 0, 0, 0, 0), -- Green Bennis Chainmail
  (1013, 1040044, 12000, 19, 0, 0, 0, 0, 0), -- Red Hunter's Armor
  (1013, 1040033, 7500, 20, 0, 0, 0, 0, 0), -- Green Bennis Chainmail
  (1013, 1041052, 12000, 21, 0, 0, 0, 0, 0), -- Black Huntress Armor
  (1013, 1062004, 6000, 22, 0, 0, 0, 0, 0), -- Bennis Chain Pants
  (1013, 1060036, 9600, 23, 0, 0, 0, 0, 0), -- Red Hunter's Pants
  (1013, 1061047, 9600, 24, 0, 0, 0, 0, 0), -- Red Huntress Pants
  (1013, 1002096, 4500, 25, 0, 0, 0, 0, 0), -- Dark Tiberian
  (1013, 1002119, 7200, 26, 0, 0, 0, 0, 0), -- Green Guise
  (1013, 1040039, 7500, 27, 0, 0, 0, 0, 0), -- Black Sneak
  (1013, 1040046, 12000, 28, 0, 0, 0, 0, 0), -- Dark Brown Stealer
  (1013, 1041047, 7500, 29, 0, 0, 0, 0, 0), -- Dark Sneak
  (1013, 1041054, 12000, 30, 0, 0, 0, 0, 0), -- Blue Steal
  (1013, 1060027, 6000, 31, 0, 0, 0, 0, 0), -- Dark Brown Sneak Pants
  (1013, 1060038, 9600, 32, 0, 0, 0, 0, 0), -- Dark Brown Stealer Pants
  (1013, 1061041, 6000, 33, 0, 0, 0, 0, 0), -- Dark Sneak Pants
  (1013, 1061049, 9600, 34, 0, 0, 0, 0, 0), -- Blue Steal Pants
  (1013, 1072058, 4680, 35, 0, 0, 0, 0, 0), -- Red Whitebottom Boots
  (1013, 1072059, 4680, 36, 0, 0, 0, 0, 0), -- Orange Whitebottom Boots
  (1116, 2022001, 400, 1, 0, 0, 0, 0, 0), -- Red Bean Porridge
  (1116, 2000000, 50, 2, 0, 0, 0, 0, 0), -- Red Potion
  (1116, 2000001, 150, 3, 0, 0, 0, 0, 0), -- Orange Potion
  (1116, 2000002, 350, 4, 0, 0, 0, 0, 0), -- White Potion
  (1116, 2000003, 220, 5, 0, 0, 0, 0, 0), -- Blue Potion
  (1116, 2002000, 500, 6, 0, 0, 0, 0, 0), -- Warrior Potion
  (1116, 2002001, 500, 7, 0, 0, 0, 0, 0), -- Magic Potion
  (1116, 2002002, 500, 8, 0, 0, 0, 0, 0), -- Sniper Potion
  (1116, 2002003, 500, 9, 0, 0, 0, 0, 0), -- Dexterity Potion
  (1116, 2002004, 500, 10, 0, 0, 0, 0, 0), -- Speed Potion
  (1116, 2010003, 80, 11, 0, 0, 0, 0, 0), -- Meat
  (1116, 2020005, 180, 12, 0, 0, 0, 0, 0), -- Hot Dog
  (1116, 2020006, 480, 13, 0, 0, 0, 0, 0), -- Hot Dog Supreme
  (1116, 2020014, 2000, 14, 0, 0, 0, 0, 0), -- Melting Cheese
  (1116, 2020015, 2500, 15, 0, 0, 0, 0, 0), -- Reindeer Milk
  (1116, 2010005, 150, 16, 0, 0, 0, 0, 0), -- Lemon
  (1116, 2022000, 1120, 17, 0, 0, 0, 0, 0), -- Pure Water
  (1116, 2020016, 3000, 18, 0, 0, 0, 0, 0), -- Sunrise Dew
  (1116, 2020017, 3750, 19, 0, 0, 0, 0, 0), -- Sunset Dew
  (1116, 2060000, 1, 20, 0, 0, 0, 0, 0), -- Arrows for Bows
  (1116, 2061000, 1, 21, 0, 0, 0, 0, 0), -- Arrows for Crossbows
  (1116, 2070000, 500, 22, 0, 0, 0, 0, 0), -- Subi Throwing Stars
  (1114, 2022001, 400, 1, 0, 0, 0, 0, 0), -- Red Bean Porridge
  (1114, 2000000, 50, 2, 0, 0, 0, 0, 0), -- Red Potion
  (1114, 2000001, 150, 3, 0, 0, 0, 0, 0), -- Orange Potion
  (1114, 2000002, 350, 4, 0, 0, 0, 0, 0), -- White Potion
  (1114, 2000003, 220, 5, 0, 0, 0, 0, 0), -- Blue Potion
  (1114, 2002000, 500, 6, 0, 0, 0, 0, 0), -- Warrior Potion
  (1114, 2002001, 500, 7, 0, 0, 0, 0, 0), -- Magic Potion
  (1114, 2002002, 500, 8, 0, 0, 0, 0, 0), -- Sniper Potion
  (1114, 2002003, 500, 9, 0, 0, 0, 0, 0), -- Dexterity Potion
  (1114, 2002004, 500, 10, 0, 0, 0, 0, 0), -- Speed Potion
  (1114, 2010003, 80, 11, 0, 0, 0, 0, 0), -- Meat
  (1114, 2020005, 180, 12, 0, 0, 0, 0, 0), -- Hot Dog
  (1114, 2020006, 480, 13, 0, 0, 0, 0, 0), -- Hot Dog Supreme
  (1114, 2020014, 2000, 14, 0, 0, 0, 0, 0), -- Melting Cheese
  (1114, 2020015, 2500, 15, 0, 0, 0, 0, 0), -- Reindeer Milk
  (1114, 2010005, 150, 16, 0, 0, 0, 0, 0), -- Lemon
  (1114, 2022000, 1120, 17, 0, 0, 0, 0, 0), -- Pure Water
  (1114, 2020016, 3000, 18, 0, 0, 0, 0, 0), -- Sunrise Dew
  (1114, 2020017, 3750, 19, 0, 0, 0, 0, 0), -- Sunset Dew
  (1114, 2120000, 35, 20, 0, 0, 0, 0, 0), -- Pet Food
  (1114, 4003010, 1000, 21, 0, 0, 0, 0, 0), -- Black Dye
  (1114, 4003011, 1000, 22, 0, 0, 0, 0, 0), -- White Dye
  (1114, 4003012, 1000, 23, 0, 0, 0, 0, 0), -- Red Dye
  (1114, 4003013, 1000, 24, 0, 0, 0, 0, 0), -- Yellow Dye
  (1114, 4003014, 1000, 25, 0, 0, 0, 0, 0), -- Blue Dye
  (1114, 2030000, 400, 26, 0, 0, 0, 0, 0), -- Return Scroll - Nearest Town
  (1114, 2030009, 1000, 27, 0, 0, 0, 0, 0), -- Return Scroll to El Nath
  (1114, 2060000, 1, 28, 0, 0, 0, 0, 0), -- Arrows for Bows
  (1114, 2061000, 1, 29, 0, 0, 0, 0, 0), -- Arrows for Crossbows
  (1114, 2070000, 500, 30, 0, 0, 0, 0, 0), -- Subi Throwing Stars
  (1113, 1072079, 3600, 1, 0, 0, 0, 0, 0), -- Red Snowshoes
  (1113, 1072080, 3600, 2, 0, 0, 0, 0, 0), -- Blue Snowshoes
  (1113, 1072081, 3600, 3, 0, 0, 0, 0, 0), -- Green Snowshoes
  (1113, 1072082, 3600, 4, 0, 0, 0, 0, 0), -- Black Snowshoes
  (1113, 1002104, 7200, 5, 0, 0, 0, 0, 0), -- Jousting Helmet
  (1113, 1002120, 12000, 6, 0, 0, 0, 0, 0), -- Great Brown Helmet
  (1113, 1040040, 12000, 7, 0, 0, 0, 0, 0), -- Red Hwarang Shirt
  (1113, 1040050, 20000, 8, 0, 0, 0, 0, 0), -- Blue Sky
  (1113, 1060031, 9600, 9, 0, 0, 0, 0, 0), -- Brown Martial Arts Pants
  (1113, 1060042, 16000, 10, 0, 0, 0, 0, 0), -- White Martial Arts Shorts
  (1113, 1051006, 21600, 11, 0, 0, 0, 0, 0), -- Red Engrit
  (1113, 1051012, 36000, 12, 0, 0, 0, 0, 0), -- Silver Fitted Mail
  (1113, 1002108, 7200, 13, 0, 0, 0, 0, 0), -- Black Jester
  (1113, 1002129, 12000, 14, 0, 0, 0, 0, 0), -- Green Matty
  (1113, 1050013, 21600, 15, 0, 0, 0, 0, 0), -- White Wizard Robe
  (1113, 1050021, 36000, 16, 0, 0, 0, 0, 0), -- Dark Chaos Robe
  (1113, 1041050, 12000, 17, 0, 0, 0, 0, 0), -- Purple Fairy Top
  (1113, 1041059, 20000, 18, 0, 0, 0, 0, 0), -- Black Amoria Top
  (1113, 1061044, 9600, 19, 0, 0, 0, 0, 0), -- Purple Fairy Skirt
  (1113, 1061054, 16000, 20, 0, 0, 0, 0, 0), -- Black Amoria Skirt
  (1113, 1002111, 7200, 21, 0, 0, 0, 0, 0), -- Brown Hawkeye
  (1113, 1002124, 12000, 22, 0, 0, 0, 0, 0), -- Brown Pole-Feather Hat
  (1113, 1040044, 12000, 23, 0, 0, 0, 0, 0), -- Red Hunter's Armor
  (1113, 1040052, 20000, 24, 0, 0, 0, 0, 0), -- Brown Legolier
  (1113, 1041052, 12000, 25, 0, 0, 0, 0, 0), -- Black Huntress Armor
  (1113, 1041061, 20000, 26, 0, 0, 0, 0, 0), -- Brown Legolia
  (1113, 1060036, 9600, 27, 0, 0, 0, 0, 0), -- Red Hunter's Pants
  (1113, 1060044, 16000, 28, 0, 0, 0, 0, 0), -- Brown Legolier Pants
  (1113, 1061047, 9600, 29, 0, 0, 0, 0, 0), -- Red Huntress Pants
  (1113, 1061056, 16000, 30, 0, 0, 0, 0, 0), -- Brown Legolia Pants
  (1113, 1002119, 7200, 31, 0, 0, 0, 0, 0), -- Green Guise
  (1113, 1002133, 12000, 32, 0, 0, 0, 0, 0), -- Green Burgler
  (1113, 1040046, 12000, 33, 0, 0, 0, 0, 0), -- Dark Brown Stealer
  (1113, 1040057, 20000, 34, 0, 0, 0, 0, 0), -- Green Knucklevest
  (1113, 1041054, 12000, 35, 0, 0, 0, 0, 0), -- Blue Steal
  (1113, 1051015, 36000, 36, 0, 0, 0, 0, 0), -- Purple Avenger
  (1113, 1060038, 9600, 37, 0, 0, 0, 0, 0), -- Dark Brown Stealer Pants
  (1113, 1060049, 16000, 38, 0, 0, 0, 0, 0), -- Blue Knucklevest Pants
  (1113, 1061049, 9600, 39, 0, 0, 0, 0, 0), -- Blue Steal Pants
  (1113, 1072060, 4680, 40, 0, 0, 0, 0, 0), -- Pink Whitebottom Boots
  (1113, 1072061, 4680, 41, 0, 0, 0, 0, 0), -- Blue Whitebottom Boots
  (1112, 1302008, 22000, 1, 0, 0, 0, 0, 0), -- Gladius
  (1112, 1302010, 30000, 2, 0, 0, 0, 0, 0), -- Cutlus
  (1112, 1312005, 22000, 3, 0, 0, 0, 0, 0), -- Fireman's Axe
  (1112, 1312006, 30000, 4, 0, 0, 0, 0, 0), -- Dankke
  (1112, 1322013, 22000, 5, 0, 0, 0, 0, 0), -- War Hammer
  (1112, 1322015, 30000, 6, 0, 0, 0, 0, 0), -- Heavy Hammer
  (1112, 1332010, 22000, 7, 0, 0, 0, 0, 0), -- Reef Claw
  (1112, 1332011, 30000, 8, 0, 0, 0, 0, 0), -- Halfmoon Zamadar
  (1112, 1372004, 22000, 9, 0, 0, 0, 0, 0), -- Mithril Wand
  (1112, 1372005, 30000, 10, 0, 0, 0, 0, 0), -- Wizard Wand
  (1112, 1402005, 26000, 11, 0, 0, 0, 0, 0), -- Scimitar
  (1112, 1402006, 36000, 12, 0, 0, 0, 0, 0), -- Lionheart
  (1112, 1412004, 26000, 13, 0, 0, 0, 0, 0), -- Blue Axe
  (1112, 1412005, 36000, 14, 0, 0, 0, 0, 0), -- Niam
  (1112, 1422004, 26000, 15, 0, 0, 0, 0, 0), -- Mithril Maul
  (1112, 1422005, 36000, 16, 0, 0, 0, 0, 0), -- Sledgehammer
  (1112, 1432003, 26000, 17, 0, 0, 0, 0, 0), -- Forked Spear
  (1112, 1432004, 36000, 18, 0, 0, 0, 0, 0), -- Nakamaki
  (1112, 1442004, 26000, 19, 0, 0, 0, 0, 0), -- Mithril Pole Arm
  (1112, 1442005, 36000, 20, 0, 0, 0, 0, 0), -- Axe Pole Arm
  (1112, 1452004, 26000, 21, 0, 0, 0, 0, 0), -- Ryden
  (1112, 1452005, 36000, 22, 0, 0, 0, 0, 0), -- Red Viper
  (1112, 1462004, 26000, 23, 0, 0, 0, 0, 0), -- Eagle Crow
  (1112, 1462005, 36000, 24, 0, 0, 0, 0, 0), -- Heckler
  (1112, 1472008, 26000, 25, 0, 0, 0, 0, 0), -- Steel Guards
  (1112, 1472011, 36000, 26, 0, 0, 0, 0, 0), -- Bronze Guardian
  (1112, 1092010, 24000, 27, 0, 0, 0, 0, 0), -- Red Cross Shield
  (1112, 1092012, 40000, 28, 0, 0, 0, 0, 0); -- Battle Shield
COMMIT;

/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed
