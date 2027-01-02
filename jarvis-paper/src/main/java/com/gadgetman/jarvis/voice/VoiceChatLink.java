package com.gadgetman.jarvis.voice;

import com.gadgetman.jarvis.voice.svc.SvcVoicePlugin;
import com.gadgetman.jarvis.voice.svc.VoiceHost;
import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import org.bukkit.Bukkit;

/**
 * The only Paper class that touches Simple Voice Chat's API. Only use it once
 * that plugin is known to be installed: without it, loading this class fails.
 * {@link PaperVoice} is created on every server, so it must not name the API.
 */
final class VoiceChatLink {

    private final SvcVoicePlugin svc;

    private VoiceChatLink(SvcVoicePlugin svc) {
        this.svc = svc;
    }

    /** Registers Jarvis with Simple Voice Chat; null when it offers no service. */
    static VoiceChatLink open(VoiceHost host) {
        BukkitVoicechatService service = Bukkit.getServicesManager().load(BukkitVoicechatService.class);
        if (service == null) return null;
        SvcVoicePlugin svc = new SvcVoicePlugin(() -> host);
        service.registerPlugin(svc);
        svc.refresh();
        return new VoiceChatLink(svc);
    }

    void close() {
        svc.detach();
    }
}
