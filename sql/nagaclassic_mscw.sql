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

/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed
