# Testing

GameTests live in the `gametest` source set (`src/gametest`, test mod id `coppergolemsrevamped-test`),
registered through the `fabric-gametest` entrypoint list in `src/gametest/resources/fabric.mod.json`.
`./gradlew build` runs them via `check` (`runGameTest`). Fabric GameTest API reference:
[vanilla-copper-golem.md](vanilla-copper-golem.md) section 10. The client GameTest (below) is
not part of `check`.

## Tests

Per class, with the `@GameTest` method count. Detail of what each test checks is on the feature page.

- `TransporterTest` (10): `transporterMovesEverything` (12 stacks, two item types, A to B with exact counts,
  `maxTicks = 2400`, a run needs ~1200 ticks), plus the shared `ai/Interact` tests `standPosPicksNearestOneBlockSpot`,
  `reachRules`, `openChestClosesAfterTimer`, `killedGolemDoesNotLeakOpener`, `walkingAwayClosesChest`,
  `transporterStandsCloseAndOpensLids`, `walledOffChestUsesTwoBlockFallback` (see [interaction.md](interaction.md)), and the
  types-B-refuses rule `keepLayoutLeavesTypesBCannotTake`, `carryBRefusesGoesBackToA` ([transporter.md](../features/transporter.md)).
- `GolemDataTest` (7, the round trip covers `group_similar`, `remember_items`, `auto_sort`, incl. `legacyKeepLayoutMigrates`): `golemDataSurvivesSaveLoad` (full entity round trip: `Entity#saveWithoutId` into
  `TagValueOutput`, then `Entity#load` of a fresh golem from `TagValueInput`; proves `GolemData` is a persistent
  attachment, not just that its codec works), the lenient codec `oldSaveGetsDefaults`, `badStackAndFieldAreTolerated`,
  `longerItemsListKeepsExtras`, `shortItemsListIsPaddedOnAccess` ([oxidation.md](../features/oxidation.md)),
  `assignAreaHelpers` (pure `AssignMode:areaFits`; `assignmentHasNoRange` accepts a block 100 away).
- `CoreFeedbackTest` (14): `throwingGolemBacksOff` (the `GolemTicker` safety net; the class sets `GolemTicker.rethrow = true` statically so every other test still fails on exceptions), spawn chest (`spawnChestFromBuildPattern`, `spawnChestPrefillRules`), profession switch hands
  items to the player (`switchMovesItemsToPlayer`, `switchDropsRestAtPlayerWhenFull`), None stands still
  (`noneProfessionStandsStill`), auto profession name (`professionShownAsName`, `playerNameTagIsKept`), `WalkTo`
  (`walkToStopsNextToBlock`, `areaAssignDoesNotWalkBlockAssignDoes`, `MenuTest:showNeverMovesTheGolem`), area clamp
  (`areaCornerIsCappedNotRejected`), `everyProfessionHasHelp`. See [gui.md](../features/gui.md),
  [assign-mode.md](../features/assign-mode.md).
- `MenuTest` (32, incl. `settingsAutoSortToggleIsChestSorterOnly`, `settingsRememberItemsToggleIsChestSorterOnly`, `settingsGroupSimilarToggleIsChestSorterOnly`, `settingsStackVerticallyToggleIsChestSorterOnly`, `settingsClearRememberedItemsIsChestSorterOnly`, `settingsDistributionToggleIsDistributorOnly`, incl. `settingsKeepLayoutToggles`, `settingsHasNoSaveTools`, `settingsStripLogsToggleIsLumberOnly`, incl. `professionTabIsCentredAndWraps`): the tabbed menu. `opensOnStatusWithTabBar`, `noBackButtonAndCrafterBarHasRecipe` (no Back cell on any tab of any profession, Crafter bar has 6 tabs with Recipe before Inventory), `tabSwitchKeepsTheMenuInstance` (sets
  `player.containerMenu`, clicks tabs and checks it is still the same menu), `controlCellsSwallowEveryOtherClick`,
  `noneSwitchesWithoutConfirm`, `confirmFlowAndCancel`, `targetsShowAndClear`, `targetsAreaClearAndColumns`,
  `lumberAndFarmerLayouts` (cell positions of every profession's Inventory tab), `settingsFollowToggle`, `settingsFreezeToggle`,
  `statusShowsToolCarriedAndHolding`, `recipeCellSetsACopyAndClearsWithAnEmptyHand` (cursor of 10 planks stays 10, template
  1), `recipeCellOtherClicksConserveItems`, `inputCellWithoutTemplateRefusesItems`, `recipeCellKeepsTheSurplusOfAnOddStack`,
  `ghostCellsCannotBeTaken` (PICKUP,
  QUICK_MOVE, CLONE, PICKUP_ALL, SWAP, THROW on the ghost output and a faded cell; no display copy escapes, item count
  conserved), `realOutputIsStillTakeOnly`, `handToolIsDisplayOnlyAndNeverDrops` (kills a golem, counts the drops), `vanillaThrowNeverSeesTheDisplayCopy`,
  `handDisplayRules`. The mock player (`makeMockServerPlayerInLevel`) can open and close menus, so reopen paths run too.
  See [gui.md](../features/gui.md).
- `StorageMenuTest` (26): the Storage plan pages: `overviewShowsOneCellPerBlock`, `menuNeedsNoResourcePack`, `leftClickPaintsOneChest`, `shiftLeftPaintsTheRow`, `rightClickHandsBack`, `legendSelectsBrushAndEraserUnpaints`, `overviewShiftLeftPaintsBlockAndRightFlashes`, `evenToggleCallsSetEven`, `replanComparesThenKeepsOrApplies`, `layoutSlotsSaveLoadClear`, `bannerAndHints`, `tallBlockPagesThroughParts`, `storageButtonIsChestSorterOnly`, `otherClickTypesChangeNothing`, `doubleClickIsDebounced`, `overviewPagesBeyond45Blocks`, `columnsShiftClickPaintsTheColumn`, `pagesRefreshAfterExternalChange`, `doubleChestsAlongXAreOneColumnTwoRows`, `shiftRowsEqualPlannerUnitsInADeepBlock`, `applyAfterChangeShowsNewComparison`, `loadMakesAnotherPlayersPreviewStale`, `openBlockStaysTheSameBlock`, `overviewFollowsTheAreaCornersNotTheInput`, `startSideCyclesOnTheSettingsPage`, `acrossTheWallToggleOnTheSettingsPage` ([storage-menu.md](../features/storage-menu.md)).
- `HallBrowserTest` (18): the `/cg` storage hall browser, all synchronous (the `AutoSorters` registry is cleared inside each test): `noHallShowsCentredMessageAndSettings`, `hallWithinRangeIsFoundAndBeyondIsNot` (127.5 vs 130), `nearestOfTwoHallsIsChosen`, `unloadedAreaIsNotLoadedOrOffered`, `playerMovingAwayDropsTheHall` (keeps inside 160), `listingAggregatesAcrossChestsIncludingDoublesAndInput`, `differentComponentsStaySeparateEntries`, `searchFiltersCaseInsensitivelyAndClears`, `sortModesOrderTheCells`, `pagesBeyond45Items`, `clickFlashesExactlyTheChestsHoldingTheItem`, `settingsButtonOpensTheSettingsDialog` (opener seam `HallMenu.settingsOpener`, dialogs parse), `searchTextDecodingAndLimits`, `idSearchMatchesThePathOrAFullId`, `loreIsTrimmedBelowTheLimit`, `secondClickReplacesTheFirstFlash`, `doubleChestHalfNeedsItsPartner`, `everyClickTypeLeavesEverythingUnchanged` (SWAP with buttons 0-8 and 40) ([hall-browser.md](../features/hall-browser.md)).
- `StoragePlanTest` (54): the storage plan, mostly pure (categories, blocks incl. the walk order by start side `everyStartSideRunsTheLineHallStraight`, `gridHallStartsAtTheChosenEdge`, `aJumpingWalkIsMarkedRestart`, `startSideIsSavedAndOldValuesReadNorth`, plan, growth/shrink, placement, codec; `plannerPacksCategoriesInImportanceOrder`, `saveFromBeforeTheReorderKeepsItsCategories`; one item per chest: `bigStocksGetOwnChestsAndSmallOnesShare`, `tooFewChestsDemoteTheSmallestBigItems`, `thresholdHasHysteresis`, `plannerAssignsOwnChestsPerItemAndPlacementFollows` (ores and wool), `rebalanceIsPeriodicAndStable`, `acrossTheWallPicksTheWithinBlockStartSide`, `acrossAndOwnersAreSavedLeniently`, `incomingItemGoesToItsOwnChest`, `fullOwnChestSpillsWithoutLoss`, `unknownItemTakesAnOwnedChestAsLastResort`, `carryInFlightDoesNotChangeTheAssignment`, `demotionTiesAndStraySmallItemsDoNotFlip`), see [storage-plan.md](../features/storage-plan.md).
- `ConsolidateTest` (12, adds `contentSortKeepsVariantsApartAndIsIdempotent`, `contentSortSkipsOversizedStacks`, `idleGolemSortsADoubleChestAsOne`, `keepLayoutDisablesContentSorting`, `unplannedModeNeverSortsContents`, `replacedBlockIsNeverSorted`, `ownChestCountHasHysteresisAndKeepsTheFullestChests`; first five: `splitItemConsolidatesIntoOneChest` (pinned own chests, same-tier rank 2), `splitSmallItemEndsUpInOneChest`, `equalAmountsMergeOnceWithoutPingPong`, `itemAssignNeverGivesMoreChestsThanStockNeeds`, `idleGolemSortsAChestAndLeavesSortedOnesAlone` (merge, ascending ids, sorted chest untouched, no loss). See [storage-plan.md](../features/storage-plan.md) "Consolidation", [chest-sorter.md](../features/chest-sorter.md) "Sorting chest contents".
- `SorterTeamTest` (26, incl. `contentSortClaimsKeepMembersOffTheSameChest`): `supporterBindsViaInputMirrorsAndKeepsTheLeadersPlan`, `unboundSupporterIdlesAndRoleToggleSwitches`, `changingTheInputRebindsOrUnbinds`, `leaderStaysIndependentAndAssignModeBindsSupporters` (real `AssignMode` click path), `supporterHidesSorterSettingsAndAreaButtons`, `armingASupportersInputShowsTheNearestLeaderInput`, `leaderNotLoadedSupporterKeepsItsCopy`, `professionChangesNeverWipeTheSharedPlan`, `supporterBackToLeaderDetachesAndStaysForeign`, `supportersDeliverByTheLeadersPlan`, `sharedBookingNeverOverfills`, `frozenMatesBookNothing`, `reorderClaimsKeepMembersOffTheSameSource`, `paintingFromASupporterChangesTheLeadersPlan`, `aTeamIsOneHallForHighlightsAndTheBrowser`, `aDifferentOverlappingHallStaysForeign`, `releasingOneMembersTicketsKeepsTheOthers`, `twoGolemsSortFasterThanOne`, `roleIsSavedLeniently`, `anchorResetCopiesOnWrite`, `applyNeedsTheSamePlanObject`, `idleSupporterReturnsItsCarryAndReleasesTickets`, `aVanishedLeaderUnbindsAfterAWhile`, `roleToggleMessagesWarn`, `supporterNametagHasSuffix` ([sorter-teams.md](../features/sorter-teams.md)). Golem UUIDs cannot be chosen in a test (`setUUID` after spawn does not re-index the level lookup), which no longer matters: roles, not UUID order, decide.
- `ReorderTest` (20, incl. `itemInAnotherItemsOwnChestMovesToItsOwn`, `itemsLockedInEachOthersChestsSwapThroughOverflow`, `threeItemsLockedInACycleResolve`): wrong category moves, input priority, wrong sub, no target stays (no ping-pong), Overflow drains back, no loss when the target fills mid-trip, counter, changed layout, no carry loop when the target fills, full source falls back to the input, untakeable stack, other Auto-sort areas left alone, preview/apply/invalidate/copy, batch paint/countPresent/geometry. Not tested: the unreachable-source skip (900-tick walk). See [storage-plan.md](../features/storage-plan.md), Reorder.
- `ChestSorterTest` (33): `carryHas27Slots`, `oldNineSlotSavePadsTo27`, `tallReachPredicate`, `deliversIntoChestFiveBlocksUp` (tower of 6 chests, golem on the floor), `movesAtDoubleTheTransporterLimit`, `areaLimit64`, `scanFindsChestsAcrossChunkBorders`, `readingOrderIsLongAxisThenOtherAxisThenTopDown`, Auto sort off (`autoSortOffNewTypeStays`), `unassignedSorterIdles`, `sortsOnlyIntoHoldingChests`,
  `unplaceableItemsStayInTheInput`, `takesOnlyWhatFits`, `overflowStaysInTheInput`, `rememberedItemsKeepAnEmptiedChestATarget`, `clearedMemoryForgetsTheEmptiedChest`, `rememberOffRecordsAndUsesNothing`, `chestsOutsideTheAreaAreIgnored`,
  `keepsLayout`, `keepLayoutNeverFillsEmptyChest`, `unstackableGoesToChestHoldingIt`, `movesAtTheTransferLimit` (32 per window),
  group similar items (`groupOffKeepsTheExactItemRule`, `groupOnPlacesSimilarItems`, `groupOnItemWithoutGroupUsesTheExactRule`, `groupOnHandListAncientDebrisWithIronIngot`, `groupOnUsesRememberedItems`, `groupPathPredicatesHaveNoFalsePositives`),
  stack vertically (`stackOffIgnoresTheChestAbove`, `stackOnOverflowGoesToTheChestAbove`, `stackOnOverflowGoesToTheChestBelow`, `stackOnGapBreaksTheStack`, `stackOnSharesRememberedItems`)
  ([chest-sorter.md](../features/chest-sorter.md)). Each sets its own input chest and an area on the test's floor; chests
  outside the area (neighbour tests) never interfere, which the old 32-block vanilla search did not guarantee.
- `CleanerTest` (11): `cleansItemsInsideArea`, `areaLimit16`, `partialPickupConservesItems`, `borderItemIgnored`,
  `skipRuleExpires`, `deliversWhenOnlySkippedItemsRemain`, `unreachableItemDoesNotBlock`, `pickupWorksFromSpawnTick`,
  `opensOutputChestWhenDelivering`, `keepLayoutDeliversOnlyOntoMatchingStacks`, `keepLayoutLeavesUndeliverableTypes` ([cleaner.md](../features/cleaner.md)).
- `CrafterTest` (14): `craftsSticksUntilOutputFull`, `craftsRepeaterWithPerCellSlots`, `fullOutputChestKeepsProductAndResumes`,
  `noCraftWithoutTable`, `noCraftWhenTableReplaced`, `deliversEverythingWhenTemplateCleared`, `staleInputItemsAreDelivered`,
  `lidsOpenAndReachIsOneBlock`, `guiLayoutIsOneRememberingGrid`, `recipeTabShowsTheTemplateAsGhosts`, `shiftClickFillsRememberedInputOnly`,
  `itemsDropOnProfessionChange`, `keepLayoutUsesOnlyTakeablesAndMerges`, `keepLayoutOutputWithoutMatchingStackCountsAsFull` ([crafter.md](../features/crafter.md)).
- `FarmerTest` (22+): `harvestsReplantsAndOutputs`, `tillsDirtWithHoe`, `wornHoeIsSwappedNotLost`,
  `harvestWithNearlyFullCarryLosesNothing`, `stemSeedsIgnored`, `seedsGoToSeedChestRestToOutput`, `seedsOverflowToOutput`,
  `noSeedChestSeedsToOutput`, `axeHarvestsFruitLeavesStems`, `hoeIgnoresMelons`, `wornHoeReplacedOnlyByHoe`,
  `wornAxeReplacedOnlyByAxe`, `noReplacementKeepsWornHoe`, `noReplacementKeepsWornAxe`, `emptySlotTakesFirstToolAndFilter`,
  `fieldLimit9`, `fieldClickedOnCropLayer`, `fieldClickedBelowSoil`, `seedDefinition`, `hoeWorkSwingsAndReturnsToIdle`, `swingCounts`, `keepLayoutFetchesAndDeliversAroundTheLayout` ([farmer.md](../features/farmer.md)). The nearly-full-carry test forces the drop roll
  through the global hook `FarmerLogic:testDropRolls` (a list: each test adds its own hook filtered to its own crop positions and removes it at the end, since tests run in parallel).
- `LumberTest` (43, incl. `leafBoxedTrunkIsFelledAfterBreakingLeaves`, `unreachableTreeIsFelledByCheating` (was `unreachableTreeIsSkipped`), the never-stuck escalation of lumber.md, `professionChangeForgetsTransientState` (Lumber -> Transporter -> Lumber mid-phase starts with no phase, `Profession.Forget`), `collectsDropsWhileWaitingForGrowth`, `repairsMendingAxeWhileWaitingForGrowth`, `pickupDelayedDropIsNotTakenAtOnce`, `collectsDropWhileStandingInTheSapling`, `obstructedSaplingDoesNotDrainBoneMeal`): `stripLogsGivesStrippedLogs`, `stripLogsIsVisibleStep`, `fellsMixedPlainAndStrippedTree`, `stripLogsOffByDefault`, `stripLogsNeverBreaksMendingAxe`, `strippedStateFollowsVanilla`, `fellsAlreadyStrippedTree`, `stripLogsSurvivesSaveLoad` (strip setting, see lumber.md), `brokenAxeEmptiesSlotAndRefetches` (axe at 1 durability breaks, slot empty, no exception, new axe fetched), `fellsOakFromTheGround`, `fellsBranchyTree`, `fellsTwoByTwoAndReplantsFour`, `collectsGroundDrops`, `collectsDropsOneBlockFromTheSapling`, `collectsDropInsideTheSaplingFromOutside` (drop on the sapling cell is pulled in from the safe ring),
  `bonemealGrowsTheSaplingThenFellsIt`, `fullCarryDeliversMidTreeAndContinues`, `noAxeNoWork`, `wornAxeIsSwapped`,
  `walledInTrunkIsFelledFromTwoBlocks`, `fullCycleOrder`, `dropsAreCollectedBeforeBoneMeal`, `lowSaplingStockWaitsForDropsBeforeBoneMeal`, `boneMealCyclesKeepTheSaplingStock`, `twoByTwoSiteWaitsForFourSaplings`,
  `neverStandsInTheSapling`, `stepsOutOfTheSapling`, `breakAllowedRules`, `detectTreeRules`,
  `breakTimeFollowsAxeSpeed`, `chopsHoldTheInteractionStateAndReturnsToIdle`, `toolSwingRulesAndCleanup`, `toolSwingHoldAndCleanup`, `lumberDeclaration`, `keepLayoutFetchesAndDeliversAroundTheLayout` ([lumber.md](../features/lumber.md)).
- `ButcherTest` (22, incl. `keepLayoutFoodFetchLeavesOne`, `keepLayoutSingleFoodItemIsNotTaken`, `cooldownAnimalsAreCulledFirst`, `crowdDoesNotMoveTheButcher`, `pushIsOneSidedOnlyAgainstAnimals`): `cullsSurplusKeepsEightAdultsAndCalves` (12 cows + 3 calves), `namedAndLeashedAreNeverTouched`, `protectionRules`, `countingRules`,
  `lootingThreeIsAppliedToTheKill` / `noLootingWithoutTheEnchantment` (the Looting level the loot function reads, and that the real tool is in hand during
  the hit), `durabilityGoesToTheRealStack`, `wornWeaponIsSwappedNotLost`, `breedsPigsWithCarrots`, `noBreedingAtTheBabyCap`,
  `noWeaponStillBreeds`, `cycleOrder` (recorded phases BREED, KILL, DELIVER), `dropsGoStraightToCarry` (no item entity, drops in the carry), `noCullingWithoutCarryRoom`, `fullOutputStopsCullingKeepsTheCarry`, `frozenButcherDoesNothing`,
  `butcherDeclaration` ([butcher.md](../features/butcher.md)). Each test builds a walled 6x6 pen with the chests in the wall.
- `MendingTest` (17): Mending repair with bottles and never breaking a Mending tool for Lumber, Butcher and Farmer, stored tools repaired and reused, D9 every tick, idle top-up for Butcher and Farmer, `mendingWastesNoXp` (no XP wasted, store spent first), `enchantedToolRuleParksAnyEnchantedAxe` (Efficiency axe is parked), plain tools break and are replaced (`plainAxeBreaksThenGolemFetchesNext`, `plainBreaksWhileMendingIsParked`, `butcherPlainSwordBreaksThenFetchesNext`, `farmerUsesLastPointThenFetchesNext`) ([mending.md](../features/mending.md)).
- `XpTest` (11, incl. `keepLayoutBottlesMergeOnly`, `keepLayoutNoMatchingStackKeepsTheXp`): stored XP and XP bottles for Smelter and Butcher, full chest, profession change, save/load; the smelter test uses gold ore (exactly 1.0 XP) because furnace XP of 0.7 is rounded at random per collection, which made an iron-ore version flaky ([xp-bottles.md](../features/xp-bottles.md)). Orb checks use `around(helper)`, the test's own structure box only (structures are ~15 blocks apart; a wider box counted neighbours' orbs), and the profession test discards its orbs after counting.
- `SmelterTest` (24 incl. blast furnace cases and `keepLayoutLeavesOneAndNeverFillsEmptyOutputSlots`, `keepLayoutOutputWithoutMatchingStackCountsAsFull`): even split (gold ore, exactly 1.0 XP, so the XP total is asserted exactly; iron's random rounding made a bound flaky), 8-furnace cap, furnace types, one test per never-block rule, lava bucket, freeze, Inventory layout ([smelter.md](../features/smelter.md)).
- `TransferLimitTest` (2): `transporterNeverMovesMoreThan16PerWindow` (256 items A to B, chest totals sampled every tick, at most 16 per 5-tick window, A's lid open during the whole take, at least 150 ticks), `smelterFetchOf64OreCompletes` (a fetch cut by the budget several times still gives 8 to each of 8 furnaces and 64 ingots). See [transfer-limit.md](transfer-limit.md). No existing test needed a larger tick budget.
- `TransporterFilterTest` (12): Filter tab only for the Transporter, layout equal to the Inventory tab, placing one item, filter items and mode survive save/load, old save (9 items, no mode) loads as Off and is padded, mode button cycles, Whitelist / Blacklist / Off move the right items (item conservation), empty whitelist moves nothing and the status says so, non-passing carry is still delivered, filter items go to the player on a profession change ([transporter.md](../features/transporter.md)).
- `FreezeTest` (5): `frozenTransporterMovesNothing` (200 ticks, chests unchanged, golem within 0.5 blocks),
  `unfreezingResumesTheWork`, `freezingClosesAnOpenLidAndStops`, `frozenSurvivesSaveLoad`, `frozenChestSorterDoesNotSort`
  ([freeze.md](../features/freeze.md)).
- `KeepLayoutTest` (6): Keep layout for the Transporter (A keeps 1 per slot, B's empty slots stay empty), the plain-container rule incl. the unstackable and furnace exemptions, off-case, taking-only (`takeOnlyLeavesOnePerSlotAndFillsEmptySlots`) and storing-only (`storeOnlyEmptiesSourceAndNeverFillsEmptySlots`). The Chest Sorter's Keep layout cases live in `ChestSorterTest` ([keep-layout.md](../features/keep-layout.md)).
- `ChunkLoadTest` (9, plus `unreachableFarTargetIsGivenUp`, `golemsDoNotUsePortals`): `workingGolemHoldsTicket`, `ticketMovesWithGolem`, `releasedOnNone`, `releasedOnDiscard`,
  `sharedTicketStaysForOtherGolem`, `ticketSurvivesSaveLoad`, `unloadedTargetIsNeverLoaded` (a far chest B is never
  loaded, see "Unloaded targets") ([chunk-loading.md](../features/chunk-loading.md)).

- `CollectorTest` (5): `collectsEverythingIntoTheOutput`, `fullOutputStopsTakingAndLosesNothing`, `machinesAreUntouched`, `areaLimit16`, `keepLayoutTakeLeavesOnePerSlot` ([collector.md](../features/collector.md)).
- `DistributorTest` (10): `eightTargetsTakeMultipleOfEight`, `sevenTargetsTakeMultipleOfSeven`, `doubleChestCountsAsOne`, `fewerThanNTakesNothing`, `fullTargetReturnsItsShare`, `shareLargerThanBudgetDeliveredInOneVisit`, `severalTypesOverBudgetDeliveredInOneVisit`, `keepLayoutRespectedOnBothSides` ([distributor.md](../features/distributor.md)).
- `GolemSafetyTest` (3): `followTurnsOffWhenPlayerAbsent`, `workingGolemDismounts`, `golemInsideBlockStepsOut` ([golem-safety.md](../features/golem-safety.md)).
- `OxidationTest` (4): `golemsNeverOxidize`, `statueKeepsEverythingAndRevivalRestoresIt`, `minedStatueDropsEverything`, `plainGolemStatueStaysVanilla` ([oxidation.md](../features/oxidation.md)).

- `HighlightTest` (21): settings codec/defaults (new-player defaults: Categories, All, 12, walls off), `settingsDialogHasDebugLastAndOldTemplateKeysStay` (debug is the last dialog input)/range snap/persistence, `diffIsAddsAndRemoves`, `capDropsTheFarthest`, range filter, `setSyncAndClearTrackWhatWasSent`, `flashExpires`, `fakeEntitiesCarryGlowAndColour` (glow flag and glow colour override in the data packet), `updateLoopLeavesRangeToTheSourcesAndAppliesWalls`, `commandSetUpdatesSettings`, `dialogBuildsForAnySettings`, both Show button flashes, debug collection, attachment registered at mod init, bare `/cg`, respawned player object resets state, flash channel reserved ([highlights.md](../features/highlights.md)). State-level: no packet is captured.
- `ReachTest` (11) also covers Transporter and Smelter (`transporterReachesAChestOnAPillar`, `smelterReachesAChestOnAPillar`, `*DoesNotReachThroughACeiling`): `sorterDoesNotReachThroughACeiling`, `reachesAChestFiveUpInAnOpenTower`, `reachesTheTopOfABarrelStack`, `reachesAChestBelowFromALedge`, `diagonalSpotAtSameHeightArrivesPromptly`, `defaultApproachNeverReachesThroughASlab`, `perWindowLimitsStay` (sorter 32, others 16). See [interaction.md](interaction.md).
- `PlanHighlightTest` (24) (incl. `labelHeightRangeBoundaries`, `labelsNeedThePlayerAtTheAreasHeight`): the Categories/Sorting status source (`PlanHighlights:collect`): colours per category and status, fresh chests, category filter, range, player outside the area, Off / Auto sort off, dialog category option and `set category`, double chest halls, out-of-range category clamp, labels (category runs, category-only text, status suffix, filter, off, budget), `labelConeCheck` (pure), `labelsAreConeFilteredPerPlayer`, `flashHidesPlanHighlightsForThatPlayer` (focus mode), Hide empty chests (both modes, all-empty run labels, double chest, dialog/command/old templates), registry lookup ([highlights.md](../features/highlights.md)).
- `HealthTest` (5): `suffocationDoesNothing`, `nonPlayerDamageIsIgnored`, `playerDamageHurts`, `voidAndKillStillKill`, `regeneratesOneHpPerThirtySeconds` ([health.md](../features/health.md)).

Total: 539 `@GameTest` methods (`grep -c '@GameTest' src/gametest/java/com/coppergolemsrevamped/test/*.java` per file,
`GolemGuiClientTest` and `ToolSwingClientTest` have none), so the log says `All 541 required tests passed` (see Gotchas). Update the numbers here when
you add or remove a test.

**Register every new test class** in the `fabric-gametest` list of `src/gametest/resources/fabric.mod.json`. An
unregistered class is not an error: it silently runs 0 tests and the pass count just stays lower.

## Client tests (headless sway only)

`ToolSwingClientTest` (second client entrypoint, runs in the same `runClientGameTest`): real Lumber loop on a 3-log tree,
40 screenshots (`chop-NN`) while it chops; look at them to judge the swing pose.

`GolemGuiClientTest` (`fabric-client-gametest` entrypoint, `enableClientGameTests = true` in
`build.gradle`) launches the real client, creates a singleplayer world, spawns a golem next to the
player, opens `GolemMenuOpener:open` on the server thread (on a chosen tab) and screenshots the chest menu 13 times:
no profession (Status and Profession tabs), Transporter (Status, Targets, Inventory, Settings, plus a tooltip), Chest Sorter
(Status), Cleaner (Targets), Crafter (Inventory with a remembered recipe: faded cells and the ghost output; Recipe tab), Farmer
(Inventory), Lumber (Inventory and Status).
Toasts are cleared before each screenshot so the top-right cell is visible.
Window 1280x720, GUI scale 3. Screenshots land in `build/run/clientGameTest/screenshots/`.
Task: `runClientGameTest`. It is not wired into `check`/`build` (the `runGameTest` server task is).

**Every client launch runs inside its own headless sway, never on the real display.**
Why: user rule 2026-11-15, "Ingame test (if any) always using headless sway!".

```sh
RT=$HOME/tmp/cgr-sway-run; mkdir -p $RT; chmod 700 $RT; : > <scratch>/sway.conf
# private compositor, own runtime dir, nothing inherited from the real session
XDG_RUNTIME_DIR=$RT env -u WAYLAND_DISPLAY -u DISPLAY -u SWAYSOCK -u I3SOCK \
  WLR_BACKENDS=headless WLR_LIBINPUT_NO_DEVICES=1 WLR_HEADLESS_OUTPUTS=1 WLR_RENDERER=pixman \
  ccorral -- sway -c <scratch>/sway.conf &
# a wayland-N socket and sway-ipc*.sock appear in $RT
export XDG_RUNTIME_DIR=$RT SWAYSOCK=$(ls $RT/sway-ipc*.sock) WAYLAND_DISPLAY=wayland-1
unset DISPLAY
swaymsg output HEADLESS-1 resolution 1280x720
env | grep -E 'DISPLAY|XDG_RUNTIME'   # verify: only the private ones
JAVA_HOME=<jdk-25> ccorral -- ./gradlew runClientGameTest
pkill -f "sway -c <scratch>/sway.conf"   # when done; leave nothing running
```

Kill only your own sway, by matching your private config/runtime path (as above). Never a broad `pkill sway`:
other projects run their own headless sways. `pkill -f` patterns can also match the invoking shell itself, so
keep the pattern specific (or kill by the PID of the sway you started).

Notes: the `wayland-N` number may differ (read it from `$RT`). With `DISPLAY` unset the client uses the
Wayland driver (SDL, GL via software rendering) and renders fine under pixman. Harmless log noise:
narrator (`flite`) and OpenAL device failures, `Illegal option value 0 for Anisotropic Filtering`.
If GL fails, try `WLR_RENDERER=gles2` or Xwayland of that sway; never fall back to the real display.
The sway "Failed to bind socket ... X0" error is harmless (another X server owns `:0`).

## Gotchas

- **Never assert absolute ticket/registry counts on shared chunks** (`GolemChunkLoader.areaUsers`/`users`, etc.): 8x8x8 test boxes share chunks with parallel tests, so assert per-golem state (`areaChunks(golem)`) or deltas against a baseline taken in the test.

- **The reported count is our tests + 1.** Vanilla ships a required test instance
  `minecraft:always_pass` (data pack `test_instance/always_pass.json`) and the Fabric runner runs every
  registered instance, so with N `@GameTest` methods the log says `All N+1 required tests passed`.
  It is not a double registration of our entrypoint.
- The default structure `fabric-gametest-api-v1:empty` is 8x8x8 of air with no floor. Tests that need
  ground place their own (`helper.setBlock` stone at y=0); keep chests within x/z 0..7.
- **Stay inside the 8x8x8 box, clear it first.** Blocks beyond the structure belong to neighbouring tests, whose floor/clear
  calls and grown trees overwrite them (`overviewPagesBeyond45Blocks` once placed chests out to x=30 and saw 47 of 48 chests
  at random: now a spacing-2 lattice of 4x4x3 inside the box). `LumberTest.world` clears y1..7 because grown trees of
  neighbours spill leaves into the box (a precaution; it was not the cause of the bone-meal flakes).
- **Bone-meal tests are random: find the stall, not a tight timeout.** `boneMealCyclesKeepTheSaplingStock` timed out ("trees felled: 3 on tick 9002") because the golem gave up bone-mealing after 16 misses in a row (`LumberLogic:BONE_MAX_FAILS`, was counted at both stages, ~1% of runs) and waited for natural growth; found by cloning the test 100 times and logging phase times (normal run 1000-3000 ticks, stalls 9000+). Second stall: natural leaves of the grown tree enclosed the trunk and the golem never reached it (FELL for 40000 ticks, a product issue). Fixed in the product by the never-stuck escalation (lumber.md "Never stuck"), so the tests no longer clear leaves; `boneMealCyclesKeepTheSaplingStock` asserts the tree is never skipped. Verified by cloning it 100x twice without leaf clearing: no skip, no stall (the escalation fired in 1 of 202 runs, at step 1).
- **`ExperienceOrb.getValue()` is per orb**: equal orbs spawned at one spot merge into one orb with a private `count`, so
  sum `getValue() * count` (`XpTest.orbs`, reflection); the plain sum gave "remainder as orbs: 3.0" instead of 6.
- Entity type constants are in `EntityTypes` (e.g. `EntityTypes.COPPER_GOLEM`), not `EntityType`.

## Why

Why the save/load test goes through a real entity instead of encoding `GolemData.CODEC` directly:
a codec round trip passes even if the attachment was registered without `persistent(...)`; only the
entity path catches that.
