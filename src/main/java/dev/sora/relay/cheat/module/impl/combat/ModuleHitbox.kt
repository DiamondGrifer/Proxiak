package dev.sora.relay.cheat.module.impl.combat

import dev.sora.relay.cheat.module.CheatCategory
import dev.sora.relay.cheat.module.CheatModule
import dev.sora.relay.game.entity.EntityLocalPlayer
import dev.sora.relay.game.entity.EntityPlayer
import dev.sora.relay.game.event.EventPacketInbound
import dev.sora.relay.game.event.EventTick
import org.cloudburstmc.protocol.bedrock.data.entity.EntityDataMap
import org.cloudburstmc.protocol.bedrock.data.entity.EntityDataTypes
import org.cloudburstmc.protocol.bedrock.packet.AddPlayerPacket
import org.cloudburstmc.protocol.bedrock.packet.SetEntityDataPacket
import org.cloudburstmc.protocol.bedrock.packet.StartGamePacket

/**
 * enlarges the bounding box of other PLAYERS (client-side), mobs and other entities are untouched
 */
class ModuleHitbox : CheatModule("Hitbox", CheatCategory.COMBAT) {

	private var widthValue by floatValue("Width", 1.5f, 0.6f..6f)
	private var heightValue by floatValue("Height", 1.8f, 0.6f..6f)

	// runtimeEntityId -> original (width, height)
	private val originals = mutableMapOf<Long, Pair<Float, Float>>()
	private var appliedWidth = 0f
	private var appliedHeight = 0f

	private fun otherPlayers() = session.level.entityMap.values
		.filterIsInstance<EntityPlayer>()
		.filter { it !is EntityLocalPlayer && it.runtimeEntityId != session.player.runtimeEntityId }

	private fun readSize(metadata: EntityDataMap): Pair<Float, Float> {
		val width = metadata[EntityDataTypes.WIDTH] as? Float ?: DEFAULT_WIDTH
		val height = metadata[EntityDataTypes.HEIGHT] as? Float ?: DEFAULT_HEIGHT
		return width to height
	}

	private fun sendSize(entity: EntityPlayer, width: Float, height: Float) {
		session.netSession.inboundPacket(SetEntityDataPacket().apply {
			runtimeEntityId = entity.runtimeEntityId
			metadata.put(EntityDataTypes.WIDTH, width)
			metadata.put(EntityDataTypes.HEIGHT, height)
		})
	}

	private fun applyToAll() {
		appliedWidth = widthValue
		appliedHeight = heightValue
		otherPlayers().forEach {
			originals.getOrPut(it.runtimeEntityId) { readSize(it.metadata) }
			sendSize(it, appliedWidth, appliedHeight)
		}
	}

	override fun onEnable() {
		if (!session.netSessionInitialized) return
		applyToAll()
	}

	override fun onDisable() {
		if (session.netSessionInitialized) {
			otherPlayers().forEach {
				val (width, height) = originals[it.runtimeEntityId] ?: readSize(it.metadata)
				sendSize(it, width, height)
			}
		}
		originals.clear()
	}

	// apply live when the user changes Width / Height in the menu
	private val handleTick = handle<EventTick> {
		if (widthValue != appliedWidth || heightValue != appliedHeight) {
			applyToAll()
		}
	}

	private val handlePacketInbound = handle<EventPacketInbound> {
		when (packet) {
			is StartGamePacket -> originals.clear()
			is AddPlayerPacket -> {
				if (packet.runtimeEntityId == session.player.runtimeEntityId) return@handle
				originals[packet.runtimeEntityId] = readSize(packet.metadata)
				packet.metadata.put(EntityDataTypes.WIDTH, widthValue)
				packet.metadata.put(EntityDataTypes.HEIGHT, heightValue)
			}
			is SetEntityDataPacket -> {
				if (packet.runtimeEntityId == session.player.runtimeEntityId) return@handle
				if (session.level.entityMap[packet.runtimeEntityId] !is EntityPlayer) return@handle
				// server resent the size: remember it, then override
				if (packet.metadata.containsKey(EntityDataTypes.WIDTH) || packet.metadata.containsKey(EntityDataTypes.HEIGHT)) {
					originals[packet.runtimeEntityId] = readSize(packet.metadata)
					packet.metadata.put(EntityDataTypes.WIDTH, widthValue)
					packet.metadata.put(EntityDataTypes.HEIGHT, heightValue)
				}
			}
		}
	}

	companion object {
		private const val DEFAULT_WIDTH = 0.6f
		private const val DEFAULT_HEIGHT = 1.8f
	}
}
