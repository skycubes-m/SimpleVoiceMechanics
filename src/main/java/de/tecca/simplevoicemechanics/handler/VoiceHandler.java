package de.tecca.simplevoicemechanics.handler;

import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.opus.OpusDecoder;
import de.tecca.simplevoicemechanics.SimpleVoiceMechanics;
import de.tecca.simplevoicemechanics.api.VoiceDetectionContext;
import de.tecca.simplevoicemechanics.event.VoiceDetectedEvent;
import de.tecca.simplevoicemechanics.manager.ConfigManager;
import de.tecca.simplevoicemechanics.util.AudioUtils;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Handles SimpleVoiceChat API integration and voice packet processing.
 *
 * <p>This handler:
 * <ul>
 *   <li>Registers with SimpleVoiceChat API</li>
 *   <li>Decodes Opus audio packets in real-time</li>
 *   <li>Calculates audio levels in decibels</li>
 *   <li>Fires VoiceDetectedEvent for audio above threshold</li>
 * </ul>
 *
 * @author Tecca
 * @version 1.2.0
 */
public class VoiceHandler implements VoicechatPlugin {

    /** Plugin ID for SimpleVoiceChat registration */
    private static final String PLUGIN_ID = "simplevoicemechanics";

    private final SimpleVoiceMechanics plugin;
    private VoicechatApi voicechatApi;
    private final ThreadLocal<OpusDecoder> decoder = new ThreadLocal<>();

    public VoiceHandler(SimpleVoiceMechanics plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getPluginId() {
        return PLUGIN_ID;
    }

    @Override
    public void initialize(VoicechatApi api) {
        this.voicechatApi = api;
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(MicrophonePacketEvent.class, this::onMicrophonePacket);
    }

    /**
     * Handles microphone packet events from SimpleVoiceChat.
     *
     * <p>Decodes Opus audio, calculates decibel level, and fires
     * VoiceDetectedEvent with the audio level. Each listener then
     * checks against their own threshold.
     *
     * @param event the microphone packet event
     */
    private void onMicrophonePacket(MicrophonePacketEvent event) {
        if (event.getSenderConnection() == null ||
                !(event.getSenderConnection().getPlayer().getPlayer() instanceof Player player) ||
                !plugin.isEnabled()) {
            return;
        }

        // Get audio data
        byte[] opusData = event.getPacket().getOpusEncodedData();
        if (opusData.length == 0) {
            return; // Empty packet (player stopped talking)
        }

        // Initialize a decoder per callback thread to avoid sharing decoder state.
        OpusDecoder opusDecoder = decoder.get();
        if (opusDecoder == null) {
            opusDecoder = event.getVoicechat().createDecoder();
            decoder.set(opusDecoder);
        }

        // Decode Opus to PCM samples
        opusDecoder.resetState();
        short[] samples = opusDecoder.decode(opusData);

        // Calculate audio level in decibels
        double db = AudioUtils.calculateAudioLevel(samples);

        // Simple Voice Chat receives packets off the player's region thread.
        player.getScheduler().run(plugin, task -> {
            if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isOnline() || !player.isValid()) {
                return;
            }

            if (player.hasPermission("voicelistener.bypass")) {
                return;
            }

            ConfigManager.ConfigSnapshot config = plugin.getConfigManager().snapshot();
            Location playerLoc = player.getLocation().clone();
            VoiceDetectionContext context = new VoiceDetectionContext(player, playerLoc, db, db);
            plugin.getApi().callDetectionHooks(context);

            if (context.isCancelled() || !Bukkit.isOwnedByCurrentRegion(player) ||
                    !player.isOnline() || !player.isValid()) {
                return;
            }

            Location eventLocation = player.getLocation().clone();
            if (!Bukkit.isOwnedByCurrentRegion(eventLocation)) {
                return;
            }

            // Debug logging
            if (config.isAudioLoggingEnabled()) {
                plugin.getLogger().info(String.format(
                        "[Voice Debug] %s speaking at %.1f dB | %s",
                        player.getName(),
                        context.getEffectiveDecibels(),
                        AudioUtils.getDebugInfo(samples)
                ));
            }

            VoiceDetectedEvent voiceEvent = new VoiceDetectedEvent(
                    player, eventLocation, context.getEffectiveDecibels(), config
            );
            Bukkit.getPluginManager().callEvent(voiceEvent);
        }, null);
    }

    public VoicechatApi getVoicechatApi() {
        return voicechatApi;
    }
}
