package com.kormax.felicatool.service

import com.kormax.felicatool.felica.Area
import com.kormax.felicatool.felica.CommunicationPerformance
import com.kormax.felicatool.felica.ContainerInformation
import com.kormax.felicatool.felica.CountInformation
import com.kormax.felicatool.felica.EncryptionIdentifier
import com.kormax.felicatool.felica.GetContainerPropertyCommand
import com.kormax.felicatool.felica.KeyVersion
import com.kormax.felicatool.felica.MacCommunicationProperty
import com.kormax.felicatool.felica.Node
import com.kormax.felicatool.felica.Pmm
import com.kormax.felicatool.felica.RequestProductInformationResponse
import com.kormax.felicatool.felica.SpecificationVersion
import com.kormax.felicatool.felica.System
import com.kormax.felicatool.felica.SystemStatus
import com.kormax.felicatool.felica.ValueLimitedPurseServiceProperty
import com.kormax.felicatool.service.logging.CommunicationLogEntry
import com.kormax.felicatool.ui.CardScanStep

private val REDUCED_SYSTEM_CODES =
    listOf(
        byteArrayOf(0x12.toByte(), 0xFC.toByte()),
        byteArrayOf(0x88.toByte(), 0xB4.toByte()),
        byteArrayOf(0x95.toByte(), 0x7A.toByte()),
    )

/** Context class to store discovered card data across multiple scan steps. */
data class CardScanContext(
    val systemScanContexts: List<SystemScanContext> = emptyList(),
    val scanDurationMillis: Long? = null,
    val primaryIdm: ByteArray? = null,
    val pmm: Pmm? = null,
    val primarySystemCode: ByteArray? = null,
    val discoveredSystemCodes: List<ByteArray> = emptyList(),
    val communicationPerformance: CommunicationPerformance? = null,
    val commands: CommandCapabilities = CommandCapabilities(),
    val specificationVersion: SpecificationVersion? = null,
    val containerIssueInformation: ContainerInformation? = null,
    val productInformation: RequestProductInformationResponse? = null,
    val containerIdm: ByteArray? = null,
    val containerPropertyValues: Map<GetContainerPropertyCommand.Property, ByteArray> = emptyMap(),
    val communicationLog: List<CommunicationLogEntry> = emptyList(),
    /** Step during which the scan was stopped, or null if all steps ran. */
    val interruptedStep: CardScanStep? = null,
) {
    val regularSystemContexts: List<SystemScanContext>
        get() = systemScanContexts.filterNot { isReduced(it.systemCode) }

    /** Whether the system supports fewer commands than the other systems on the card. */
    fun isReduced(systemCode: ByteArray?): Boolean =
        systemCode != null &&
            commands.requestSystemCode.supported == CommandSupport.SUPPORTED &&
            REDUCED_SYSTEM_CODES.containsBytes(systemCode) &&
            !discoveredSystemCodes.containsBytes(systemCode)

    inline fun withCommands(
        transform: CommandCapabilities.() -> CommandCapabilities,
    ): CardScanContext = copy(commands = commands.transform())

    fun withoutUnconfirmedNodes(): CardScanContext =
        copy(
            systemScanContexts =
                systemScanContexts.map { system ->
                    system.copy(
                        nodes =
                            system.nodes.filter { node ->
                                node !in system.registryPopulatedNodes ||
                                    node is System ||
                                    (node is Area && node.isRoot) ||
                                    system.hasDataFor(node)
                            },
                    )
                },
        )
}

data class SystemScanContext(
    val systemCode: ByteArray? = null,
    val nodes: List<Node> = emptyList(),
    /** Set of nodes that were populated from the registry (not discovered via search). */
    val registryPopulatedNodes: Set<Node> = emptySet(),
    val nodeKeyVersions: Map<Node, KeyVersion> = emptyMap(),
    val nodeAesKeyVersions: Map<Node, KeyVersion> = emptyMap(),
    val nodeDesKeyVersions: Map<Node, KeyVersion> = emptyMap(),
    val encryptionIdentifier: EncryptionIdentifier? = null,
    val nodeBlockCounts: Map<Node, CountInformation> = emptyMap(),
    val nodeAssignedBlockCounts: Map<Node, CountInformation> = emptyMap(),
    val nodeFreeBlockCounts: Map<Node, CountInformation> = emptyMap(),
    /** Block data stored as Map<BlockNumber, BlockData> for each node. */
    val serviceBlockData: Map<Node, Map<Int, ByteArray>> = emptyMap(),
    val nodeValueLimitedPurseProperties: Map<Node, ValueLimitedPurseServiceProperty> = emptyMap(),
    val nodeMacCommunicationProperties: Map<Node, MacCommunicationProperty> = emptyMap(),
    val systemStatus: SystemStatus? = null,
    val idm: ByteArray? = null,
    val idi: ByteArray? = null,
    val pmi: ByteArray? = null,
    /** Set of nodes discovered via force discovery that were not found in regular discovery. */
    val hiddenNodes: Set<Node> = emptySet(),
) {
    fun hasDataFor(node: Node): Boolean =
        nodeKeyVersions.containsKey(node) ||
            nodeAesKeyVersions.containsKey(node) ||
            nodeDesKeyVersions.containsKey(node) ||
            nodeBlockCounts.containsKey(node) ||
            nodeAssignedBlockCounts.containsKey(node) ||
            nodeFreeBlockCounts.containsKey(node) ||
            serviceBlockData.containsKey(node) ||
            nodeValueLimitedPurseProperties.containsKey(node) ||
            nodeMacCommunicationProperties.containsKey(node)
}
