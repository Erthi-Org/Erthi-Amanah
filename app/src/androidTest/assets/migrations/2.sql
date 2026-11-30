-- Room v2 table definitions transcribed from 364649ad0bb578e0d94bf204c99d47cf377cea7d.

CREATE TABLE `vault_items` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `serviceName` TEXT NOT NULL,
    `category` TEXT NOT NULL,
    `websiteUrl` TEXT,
    `username` TEXT,
    `email` TEXT,
    `password` TEXT NOT NULL,
    `accountIdentifier` TEXT,
    `recoveryEmail` TEXT,
    `recoveryPhone` TEXT,
    `recoveryCodes` TEXT,
    `notes` TEXT,
    `createdAt` INTEGER NOT NULL,
    `updatedAt` INTEGER NOT NULL
);
