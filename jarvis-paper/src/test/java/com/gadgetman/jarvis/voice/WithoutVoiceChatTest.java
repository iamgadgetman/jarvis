package com.gadgetman.jarvis.voice;

import com.gadgetman.jarvis.Jarvis;
import com.gadgetman.jarvis.testing.PaperTest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Simple Voice Chat is optional. On a server without it none of its classes
 * exist, and Jarvis must still start. 0.18.1 did not.
 */
class WithoutVoiceChatTest extends PaperTest {

    @Test
    void jarvisStartsAndStopsWithoutSimpleVoiceChat() throws Exception {
        Class<?> voice = new NoVoiceChat().loadClass("com.gadgetman.jarvis.voice.PaperVoice");

        Object made = assertDoesNotThrow(() -> voice.getConstructor(Jarvis.class).newInstance(jarvis));
        assertDoesNotThrow(() -> voice.getMethod("shutdown").invoke(made));
    }

    @Test
    void voiceTurnedOnWithoutSimpleVoiceChatStaysOff() throws Exception {
        jarvis.getConfig().set("voice.enabled", true);
        Class<?> voice = new NoVoiceChat().loadClass("com.gadgetman.jarvis.voice.PaperVoice");

        Object made = voice.getConstructor(Jarvis.class).newInstance(jarvis);

        assertEquals(false, voice.getMethod("register").invoke(made));
    }

    @Test
    void theTestReallyHidesSimpleVoiceChat() {
        assertThrows(ClassNotFoundException.class,
                () -> new NoVoiceChat().loadClass("de.maxhenkel.voicechat.api.VoicechatPlugin"));
    }

    /**
     * The classes a server without Simple Voice Chat has. The Paper voice
     * classes are loaded afresh here, so what they ask for comes through
     * this loader; everything else is shared with the test.
     */
    private static final class NoVoiceChat extends ClassLoader {

        NoVoiceChat() {
            super(WithoutVoiceChatTest.class.getClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("de.maxhenkel.voicechat.")) throw new ClassNotFoundException(name);
            if (!name.startsWith("com.gadgetman.jarvis.voice.PaperVoice")
                    && !name.startsWith("com.gadgetman.jarvis.voice.VoiceChatLink")
                    && !name.startsWith("com.gadgetman.jarvis.voice.svc.")) {
                return super.loadClass(name, resolve);
            }
            Class<?> c = findLoadedClass(name);
            if (c != null) return c;
            try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                if (in == null) throw new ClassNotFoundException(name);
                byte[] b = in.readAllBytes();
                return defineClass(name, b, 0, b.length);
            } catch (IOException e) {
                throw new ClassNotFoundException(name, e);
            }
        }
    }
}
