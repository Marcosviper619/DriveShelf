package com.example.domain.util

import com.example.domain.model.MediaCategory

data class ResolvedHierarchy(
    val folderPath: String,
    val seriesName: String,
    val franchiseName: String?
)

/**
 * Facade delegating to [DriveHierarchyParser] so every caller (DriveSyncEngine,
 * CatalogReclassificationService, MetadataEnricher, MetadataCatalogManager, OfflineTestModeManager)
 * uses the exact same folder-tree hierarchy, consolidation, and canonical franchise rules.
 */
object SeriesFranchiseResolver {

    fun extractFolderPathFromDrivePath(drivePath: String): String =
        DriveHierarchyParser.extractFolderPathFromDrivePath(drivePath)

    fun resolve(
        folderPath: String,
        fileName: String,
        category: MediaCategory,
        apiValidatedSeriesName: String? = null,
        multiSeriesParentPaths: Set<String> = emptySet()
    ): ResolvedHierarchy {
        val parsed = DriveHierarchyParser.resolve(
            folderPath = folderPath,
            fileName = fileName,
            rootCategory = category,
            apiValidatedSeriesName = apiValidatedSeriesName,
            multiSeriesParentPaths = multiSeriesParentPaths
        )
        return ResolvedHierarchy(
            folderPath = parsed.folderPath,
            seriesName = parsed.seriesName,
            franchiseName = parsed.franchiseName
        )
    }

    fun computeMultiSeriesParentPaths(folderPaths: Collection<String>): Set<String> =
        DriveHierarchyParser.computeMultiSeriesParentPaths(folderPaths)

    fun matchCanonicalFranchise(text: String, category: MediaCategory): String? =
        DriveHierarchyParser.matchCanonicalFranchise(text, category)

    fun cleanSeriesDisplayName(raw: String): String =
        DriveHierarchyParser.cleanSeriesDisplayName(raw)

    fun isGenericSubdivision(segment: String): Boolean =
        DriveHierarchyParser.isGenericSubdivision(segment)

    fun isGenericIssueOrSubdivision(name: String): Boolean =
        DriveHierarchyParser.isGenericIssueOrSubdivision(name)

    fun isContainerOrPublisherName(segment: String): Boolean =
        DriveHierarchyParser.isContainerOrPublisherName(segment)
}
