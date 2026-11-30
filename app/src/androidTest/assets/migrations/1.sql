-- Room v1 table definitions transcribed from c5f903742e9b23d0598ed867bc322fdbe26d586d.

CREATE TABLE `assets` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `type` TEXT NOT NULL,
    `name` TEXT NOT NULL,
    `description` TEXT NOT NULL,
    `estimatedValue` REAL,
    `currency` TEXT NOT NULL,
    `location` TEXT NOT NULL,
    `accountReference` TEXT NOT NULL,
    `notes` TEXT NOT NULL,
    `createdAt` INTEGER NOT NULL,
    `updatedAt` INTEGER NOT NULL
);

CREATE TABLE `beneficiaries` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `fullName` TEXT NOT NULL,
    `relation` TEXT NOT NULL,
    `phone` TEXT NOT NULL,
    `email` TEXT NOT NULL,
    `nationalId` TEXT NOT NULL,
    `isEmergencyContact` INTEGER NOT NULL,
    `emergencyPriority` INTEGER NOT NULL,
    `canAccessWill` INTEGER NOT NULL,
    `notes` TEXT NOT NULL,
    `createdAt` INTEGER NOT NULL,
    `updatedAt` INTEGER NOT NULL
);

CREATE TABLE `debts` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `direction` TEXT NOT NULL,
    `personName` TEXT NOT NULL,
    `amount` REAL NOT NULL,
    `currency` TEXT NOT NULL,
    `dueDate` INTEGER,
    `description` TEXT NOT NULL,
    `evidence` TEXT NOT NULL,
    `status` TEXT NOT NULL,
    `createdAt` INTEGER NOT NULL,
    `updatedAt` INTEGER NOT NULL
);

CREATE TABLE `digital_accounts` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `platform` TEXT NOT NULL,
    `accountIdentifier` TEXT NOT NULL,
    `instructions` TEXT NOT NULL,
    `subscriptionCost` REAL,
    `currency` TEXT NOT NULL,
    `notes` TEXT NOT NULL,
    `createdAt` INTEGER NOT NULL,
    `updatedAt` INTEGER NOT NULL
);

CREATE TABLE `documents` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `title` TEXT NOT NULL,
    `category` TEXT NOT NULL,
    `filePath` TEXT NOT NULL,
    `mimeType` TEXT NOT NULL,
    `notes` TEXT NOT NULL,
    `createdAt` INTEGER NOT NULL,
    `updatedAt` INTEGER NOT NULL
);

CREATE TABLE `entrusted_items` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `ownerName` TEXT NOT NULL,
    `ownerPhone` TEXT NOT NULL,
    `itemDescription` TEXT NOT NULL,
    `returnInstructions` TEXT NOT NULL,
    `evidence` TEXT NOT NULL,
    `createdAt` INTEGER NOT NULL,
    `updatedAt` INTEGER NOT NULL
);

CREATE TABLE `wills` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `title` TEXT NOT NULL,
    `content` TEXT NOT NULL,
    `audioPath` TEXT,
    `videoPath` TEXT,
    `isDraft` INTEGER NOT NULL,
    `legalDisclaimer` INTEGER NOT NULL,
    `createdAt` INTEGER NOT NULL,
    `updatedAt` INTEGER NOT NULL
);
