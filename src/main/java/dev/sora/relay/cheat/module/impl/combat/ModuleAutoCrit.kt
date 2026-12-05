package dev.sora.relay.cheat.module.impl.combat

import dev.sora.relay.cheat.module.CheatCategory
import dev.sora.relay.cheat.module.CheatModule
import dev.sora.relay.cheat.value.NamedChoice
import dev.sora.relay.game.event.EventPacketOutbound
import org.cloudburstmc.protocol.bedrock.data.inventory.transaction.InventoryTransactionType
import org.cloudburstmc.protocol.bedrock.packet.AnimatePacket
import org.cloudburstmc.protocol.bedrock.packet.InventoryTransactionPacket
import org.cloudburstmc.protocol.bedrock.packet.MovePlayerPacket

/**
 * makes every attack look like a "falling" attack to the server, so it counts as a critical hit.
 * works on every entity (players, mobs, anything attackable) and on both manual hits and KillAura hits.
 */
class ModuleAutoCrit : CheatModule("AutoCrit", CheatCategory.COMBAT) {

	private var modeValue by listValue("Mode", Mode.values(), Mode.PACKET)
	private var visualValue by boolValue("Visual", true)

	private var lastCritTick = -1L

	private val handlePacketOutbound = handle<EventPacketOutbound> {
		if (packet !is InventoryTransactionPacket
			|| packet.transactionType != InventoryTransactionType.ITEM_USE_ON_ENTITY
			|| packet.actionType != 1) return@handle

		val player = session.player

		// one fake jump per tick is enough, even if KillAura hits several entities at once
		if (player.tickExists != lastCritTick) {
			lastCritTick = player.tickExists

			val position = player.vec3Position
			val rotation = player.vec3Rotation
			modeValue.offsets.forEach { offset ->
				// netSession directly: sendPacket would re-trigger tick events (and KillAura) recursively
				session.netSession.outboundPacket(MovePlayerPacket().apply {
					runtimeEntityId = player.runtimeEntityId
					this.position = position.add(0f, offset, 0f)
					this.rotation = rotation
					this.mode = MovePlayerPacket.Mode.NORMAL
					isOnGround = false
					tick = player.tickExists
				})
			}
		}

		if (visualValue) {
			session.netSession.inboundPacket(AnimatePacket().apply {
				runtimeEntityId = packet.runtimeEntityId
				action = AnimatePacket.Action.CRITICAL_HIT
			})
		}
	}

	private enum class Mode(override val choiceName: String, val offsets: FloatArray) : NamedChoice {
		PACKET("Packet", floatArrayOf(0.1f, 0f)),
		MINI("Mini", floatArrayOf(0.01f, 0f))
	}
}
