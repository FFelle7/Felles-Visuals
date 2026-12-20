package dev.felle.visuals.music.render;

import dev.felle.visuals.music.MusicVisualizerManager;
import dev.felle.visuals.music.config.HudCorner;
import dev.felle.visuals.music.config.LyricsReveal;
import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.music.lyrics.LyricLine;
import dev.felle.visuals.music.lyrics.LyricWord;
import dev.felle.visuals.music.lyrics.LyricsResult;
import dev.felle.visuals.music.playback.PlaybackSnapshot;
import dev.felle.visuals.music.playback.TimingSource;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;

/**
 * Compact "now playing" card: album art, title (scrolls when long), artist, progress, play state and
 * lyric status. Display only; it offers no player controls. Fades with the track.
 */
public final class MusicHudRenderer {
    private static final int WIDTH = 176, ART = 34, PAD = 6, MARGIN = 6;
    /** Auto-hide keeps the HUD away through the short gaps between lines. */
    private static final long AUTO_HIDE_LINGER_NANOS = 2_500_000_000L;
    private static final int LAVENDER = 0xE6DEFF;
    private final AlbumArtTexture art = new AlbumArtTexture();
    private float visibility;
    private long lastNanos, worldLyricsSeenNanos;
    private PlaybackSnapshot lastShown;
    private LyricLine soloLine;
    private SoloTiming solo;
    private SoloTiming.Cue soloCue;
    private Caption soloCaption;
    private LyricLine lastLine;
    private Caption cached;
    private Phrasing phrasing;
    private long activeStamp = Long.MIN_VALUE;
    private float scrollX;
    private String previousText;
    private long previousTick, previousSeek = -1;
    private long elapsedSecond = -1;
    private String clockLabel;

    public void render(GuiGraphicsExtractor graphics, PlaybackSnapshot snapshot, MusicVisualizerManager.Artwork artwork, MusicVisualizerConfig config) {
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0 : Math.min(0.1f, (now - lastNanos) / 1e9f);
        lastNanos = now;
        boolean wanted = config.enabled && config.showHud && snapshot.hasTrack() && !hiddenForWorldLyrics(snapshot, config, now);
        visibility = Math.clamp(visibility + (wanted ? dt * 4f : -dt * 4f), 0f, 1f);
        if (wanted) lastShown = snapshot;
        if (visibility <= 0.01f || lastShown == null || !lastShown.hasTrack()) return;
        PlaybackSnapshot shown = wanted ? snapshot : lastShown;

        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        float ease = 1 - (1 - visibility) * (1 - visibility);
        boolean hasArt = config.showAlbumArt && art.update(artwork) && artwork != null && artwork.trackIdentity().equals(shown.track().identity());
        if (config.hudCorner == HudCorner.TOP_CENTER) {
            drawTopPill(graphics, font, shown, config, hasArt, ease, now);
            return;
        }
        Caption caption = caption(shown, config, now);
        String status = caption.lyric() ? caption.text() : lyricStatus(shown, config);
        int height = PAD * 2 + ART + (status.isEmpty() ? 0 : 11);
        HudCorner corner = config.hudCorner;
        int slide = config.reduceMotion ? 0 : Math.round((1 - ease) * 12);
        int x = corner.right() ? graphics.guiWidth() - WIDTH - MARGIN + slide : MARGIN - slide;
        int y = corner.bottom() ? graphics.guiHeight() - height - MARGIN - (corner.right() ? 0 : 52) : MARGIN;
        int accent = config.accentRgb();

        graphics.fillGradient(x, y, x + WIDTH, y + height, alpha(0xE6162034, ease), alpha(0xE608101E, ease));
        graphics.fill(x, y, x + WIDTH, y + 1, alpha(0xFF000000 | accent, ease));

        int artX = x + PAD, artY = y + PAD;
        if (hasArt) {
            graphics.blit(RenderPipelines.GUI_TEXTURED, AlbumArtTexture.ID, artX, artY, 0, 0, ART, ART, art.width(), art.height(),
                    art.width(), art.height(), alpha(0xFFFFFFFF, ease));
        } else {
            graphics.fillGradient(artX, artY, artX + ART, artY + ART, alpha(0xFF000000 | Lyrics3DRenderer.mix(accent, 0x101828, 0.55f), ease), alpha(0xFF0A1220, ease));
            drawNote(graphics, artX + ART / 2, artY + ART / 2, alpha(0xFF000000 | accent, ease));
        }

        int textX = artX + ART + PAD, textWidth = x + WIDTH - PAD - textX - 10;
        drawScrolling(graphics, font, shown.track().title(), textX, artY + 1, textWidth, alpha(0xFFF2FBFF, ease), now);
        String artist = shown.track().artist().isEmpty() ? shown.track().appLabel() : shown.track().artist();
        graphics.text(font, font.plainSubstrByWidth(artist, textWidth + 10), textX, artY + 12, alpha(0xFF93B1C4, ease), false);
        drawPlayState(graphics, x + WIDTH - PAD - 6, artY + 2, shown.playing(), alpha(0xFFE5FAFF, ease));

        long duration = shown.track().durationMs();
        long position = shown.positionAt(now);
        int barY = artY + ART - 10, barX1 = x + WIDTH - PAD;
        graphics.fill(textX, barY, barX1, barY + 2, alpha(0x33FFFFFF, ease));
        if (duration > 0 && shown.timing() != TimingSource.NONE) {
            int filled = textX + Math.round((barX1 - textX) * Math.clamp(position / (float) duration, 0f, 1f));
            graphics.fill(textX, barY, filled, barY + 2, alpha(0xFF000000 | accent, ease));
            graphics.fill(Math.max(textX, filled - 1), barY - 1, Math.min(barX1, filled + 1), barY + 3, alpha(0xFFFFFFFF, ease));
            drawSmall(graphics, font, time(position), textX, barY + 4, alpha(0xFF82A9BA, ease), false);
            drawSmall(graphics, font, time(duration), barX1, barY + 4, alpha(0xFF82A9BA, ease), true);
        }
        if (caption.lyric()) {
            int cy = y + PAD + ART + 3;
            graphics.enableScissor(x + PAD, cy-1, x + WIDTH - PAD, cy+10);
            int focus = caption.activeStart() < 0 ? 0 : font.width(status.substring(0, caption.activeStart()));
            int origin = x+PAD - follow(caption.text(), focus, font.width(status), WIDTH-2*PAD, now, shown, config);
            graphics.text(font, status, origin, cy, alpha(0xFFD8E1ED, ease), false);
            if (caption.activeStart() >= 0) graphics.text(font, status.substring(caption.activeStart(),caption.activeEnd()),
                    origin+focus,cy,alpha(0xFF000000|accent,ease),false);
            graphics.disableScissor();
        } else if (!status.isEmpty()) {
            graphics.text(font, font.plainSubstrByWidth(status, WIDTH - PAD * 2), x + PAD, y + PAD + ART + 3, alpha(0xFF7F9AAD, ease), false);
        }
    }

    /**
     * Whether the world lyrics are showing the active line, judged with the same clock and timeline as the
     * world renderer, so auto-hide never hides the HUD while the world shows nothing.
     */
    private SoloTiming.Cue activeWord(LyricLine line, long time) {
        if (line != soloLine) {
            soloLine = line;
            solo = new SoloTiming(line);
        }
        return solo.at(time);
    }

    private boolean hiddenForWorldLyrics(PlaybackSnapshot snapshot, MusicVisualizerConfig config, long now) {
        if (!config.hudAutoHide || !config.worldLyrics || !config.showLyrics
                || !snapshot.timing().usable() || !snapshot.lyrics().hasLyrics()) return false;
        var lyrics = snapshot.lyrics().lyrics();
        long time = LyricsTimeline.lyricTime(snapshot, config.timingOffsetMs, now);
        int index = LyricsTimeline.activeLine(lyrics, time);
        if (index >= 0 && (config.lyricsReveal != LyricsReveal.SINGLE
                || activeWord(lyrics.lines().get(index),time) != null))
            worldLyricsSeenNanos = now;
        return worldLyricsSeenNanos != 0 && now - worldLyricsSeenNanos < AUTO_HIDE_LINGER_NANOS;
    }

    /** A slim pill with the active lyric line (sung group lit), small artwork and elapsed time. */
    private void drawTopPill(GuiGraphicsExtractor graphics, Font font, PlaybackSnapshot shown,
                             MusicVisualizerConfig config, boolean hasArt, float ease, long now) {
        // Keep the bar steady through short words and the spaces between them.
        boolean compact = config.lyricsReveal == LyricsReveal.SINGLE && config.showLyrics
                && shown.timing().usable() && shown.lyrics().hasLyrics();
        int width = Math.min(compact ? 158 : 280, graphics.guiWidth() - 60);
        if (width < 130) width = graphics.guiWidth() - MARGIN * 2;
        if (width < 60) return;
        int height = 18;
        int x = (graphics.guiWidth() - width) / 2;
        int y = MARGIN - 2 - (config.reduceMotion ? 0 : Math.round((1 - ease) * 8));
        int accent = config.accentRgb();
        int lit = Lyrics3DRenderer.mix(LAVENDER, accent, .78f);
        rounded(graphics, x, y, width, height, 9, alpha(0xB40E0C18, ease));

        int iconX = x + 4, iconY = y + 3;
        if (hasArt) {
            graphics.blit(RenderPipelines.GUI_TEXTURED, AlbumArtTexture.ID, iconX, iconY, 0, 0, 12, 12,
                    art.width(), art.height(), art.width(), art.height(), alpha(0xFFFFFFFF, ease));
        } else {
            drawDisc(graphics, iconX + 6, iconY + 6, accent, ease);
        }

        long position = shown.positionAt(now);
        if (position / 1000 != elapsedSecond || clockLabel == null) {
            elapsedSecond = position / 1000;
            clockLabel = time(position);
        }
        String clock = shown.timing().usable() ? clockLabel : "–:––";
        if (shown.timing().usable() && shown.track().durationMs() > 0) {
            int left = x + 17, right = x+width-14;
            int progress = Math.round((right-left)*Math.clamp(position/(float)shown.track().durationMs(),0,1));
            graphics.fill(left,y+height-2,right,y+height-1,alpha(0x34FFFFFF,ease));
            graphics.fill(left,y+height-2,left+progress,y+height-1,alpha(0xBE000000 | accent,ease));
        }
        int clockWidth = Math.round(font.width(clock) * 0.75f);
        int textX = x + 21, textY = y + 5, textWidth = width - 21 - clockWidth - 14;
        Caption caption = caption(shown, config, now);
        int fullWidth = font.width(caption.text());
        int activeX = caption.activeStart() >= 0 ? font.width(caption.text().substring(0, caption.activeStart())) : 0;
        int activeWidth = caption.activeStart() >= 0
                ? font.width(caption.text().substring(caption.activeStart(), caption.activeEnd())) : 0;
        int scroll = follow(caption.text(),activeX,fullWidth,textWidth,now,shown,config);
        if (caption.lyric() && config.lyricsReveal == LyricsReveal.SINGLE && fullWidth < textWidth)
            textX += (textWidth-fullWidth)/2;
        boolean cutLeft = scroll > 0, cutRight = fullWidth - scroll > textWidth;
        int ellipsis = font.width("…") + 2;
        int clipX = x + 21 + (cutLeft ? ellipsis : 0);
        int clipEnd = x + 21 + textWidth - (cutRight ? ellipsis : 0);
        graphics.enableScissor(clipX, y + 2, Math.max(clipX + 1, clipEnd), y + height - 2);
        if (caption.activeStart() >= 0) {
            rounded(graphics, textX + activeX - scroll - 2, y + 3, activeWidth + 4, 12, 4, alpha(0x36000000 | lit, ease));
        } else if (caption.lineTimed()) {
            // A line timestamp is the only timing available: mark the entire line, never guessed words.
            rounded(graphics, textX - 2, y + 3, Math.min(fullWidth + 4, textWidth + 4), 12, 4, alpha(0x24000000 | lit, ease));
        }
        // The active lyric reads bright with its sung group in white; a track title (no active line) stays muted.
        graphics.text(font, caption.text(), textX - scroll, textY, alpha(caption.lyric() ? 0xFFDCD6EA : 0xFFA9A3BC, ease), false);
        if (caption.activeStart() >= 0)
            graphics.text(font, caption.text().substring(caption.activeStart(), caption.activeEnd()),
                    textX + activeX - scroll, textY, alpha(0xFF000000 | lit, ease), false);
        graphics.disableScissor();
        if (cutLeft) graphics.text(font, "…", textX, textY, alpha(0xFF9F98B4, ease), false);
        if (cutRight) graphics.text(font, "…", textX + textWidth - ellipsis + 2, textY, alpha(0xFF9F98B4, ease), false);

        int clockRight = x + width - 7;
        if (!shown.playing()) {
            int barX = clockRight - clockWidth - 6;
            graphics.fill(barX, y + 6, barX + 1, y + 12, alpha(0xFFB9B2CC, ease));
            graphics.fill(barX + 3, y + 6, barX + 4, y + 12, alpha(0xFFB9B2CC, ease));
        }
        drawSmall(graphics, font, clock, clockRight, y + 7, alpha(shown.playing() ? 0xFFC9C3D9 : 0xFF8F89A3, ease), true);
    }

    /** {@code lyric}: the caption is the active lyric line rather than the track title. */
    private record Caption(String text, int activeStart, int activeEnd, boolean lineTimed, boolean lyric) {}

    private int follow(String line, int activeX, int width, int space, long now, PlaybackSnapshot track, MusicVisualizerConfig c) {
        int target = Math.clamp(activeX - space * 2 / 5, 0, Math.max(0, width - space));
        if (c.reduceMotion || !line.equals(previousText) || previousSeek != track.seekGeneration()) scrollX = target;
        else scrollX += (target - scrollX) * (1f - (float)Math.exp(-22.0*(now-previousTick)*1e-9));
        previousTick = now;
        previousText = line;
        previousSeek = track.seekGeneration();
        return Math.round(scrollX);
    }

    private Caption caption(PlaybackSnapshot shown, MusicVisualizerConfig config, long now) {
        if (config.showLyrics && shown.timing().usable() && shown.lyrics().hasLyrics()) {
            // Same clock and timeline as the world lyrics: both always show the same active line.
            long lyricTime = LyricsTimeline.lyricTime(shown, config.timingOffsetMs, now);
            var lyrics = shown.lyrics().lyrics();
            int index = LyricsTimeline.activeLine(lyrics, lyricTime);
            if (index >= 0) {
                LyricLine line = lyrics.lines().get(index);
                if (config.lyricsReveal == LyricsReveal.SINGLE) {
                    var cue = activeWord(line, lyricTime);
                    if (cue == null) return new Caption(shown.track().title(), -1, -1, false, false);
                    if (cue != soloCue) {
                        soloCue = cue;
                        soloCaption = new Caption(cue.text(), 0, cue.text().length(), !line.wordTimed(), true);
                    }
                    return soloCaption;
                }
                if (line != lastLine) {
                    lastLine = line;
                    phrasing = new Phrasing(line);
                    cached = null;
                }
                long activeTimestamp = -1;
                // Use provider groups when present. Only opt into estimated
                // highlighting for line-timed songs in Highlight mode.
                if (line.wordTimed() || config.lyricsReveal == LyricsReveal.HIGHLIGHT) {
                    for (int i = 0; i < line.words().size(); i++) {
                        if (phrasing.reveal.start(i) > lyricTime) break;
                        if (lyricTime < phrasing.ends[i]) activeTimestamp = phrasing.reveal.start(i);
                    }
                }
                if (cached != null && activeStamp == activeTimestamp) return cached;
                activeStamp = activeTimestamp;
                StringBuilder text = new StringBuilder();
                int activeStart = -1, activeEnd = -1;
                for (int i = 0; i < line.words().size(); i++) {
                    LyricWord word = line.words().get(i);
                    if (i > 0 && !word.joinsPrevious()) text.append(' ');
                    int start = text.length();
                    text.append(word.text());
                    if (activeTimestamp >= 0 && phrasing.reveal.start(i) == activeTimestamp) {
                        if (activeStart < 0) activeStart = start;
                        activeEnd = text.length();
                    }
                }
                return cached = new Caption(text.toString(), activeStart, activeEnd, !line.wordTimed(), true);
            }
        }
        return new Caption(shown.track().title(), -1, -1, false, false);
    }

    private static void drawDisc(GuiGraphicsExtractor graphics, int cx, int cy, int accent, float ease) {
        rounded(graphics, cx - 6, cy - 6, 12, 12, 6, alpha(0xFF000000 | Lyrics3DRenderer.mix(accent, 0xF5EEFF, 0.3f), ease));
        rounded(graphics, cx - 4, cy - 4, 8, 8, 4, alpha(0xFF000000 | Lyrics3DRenderer.mix(accent, 0x120E21, 0.25f), ease));
        graphics.fill(cx - 1, cy - 1, cx + 1, cy + 1, alpha(0xFFC9BDDE, ease));
    }

    /** Coverage on the two side pixels keeps rounded corners soft even at a small GUI scale. */
    private static void rounded(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int radius, int color) {
        float r = Math.min(radius, Math.min(width, height) / 2f);
        int middle = (int) Math.ceil(r);
        if (height > 2*middle) graphics.fill(x,y+middle,x+width,y+height-middle,color);
        for (int row = 0; row < height; row++) {
            if (row >= middle && row < height-middle) continue;
            float dy = Math.max(0, Math.max(r - row - 0.5f, row + 0.5f - (height - r)));
            float inset = r - (float) Math.sqrt(Math.max(0, r * r - dy * dy));
            int fullInset = (int) Math.ceil(inset);
            graphics.fill(x + fullInset, y + row, x + width - fullInset, y + row + 1, color);
            if (fullInset > 0) {
                int edge = alpha(color, fullInset - inset);
                graphics.fill(x + fullInset - 1, y + row, x + fullInset, y + row + 1, edge);
                graphics.fill(x + width - fullInset, y + row, x + width - fullInset + 1, y + row + 1, edge);
            }
        }
    }

    private static String lyricStatus(PlaybackSnapshot snapshot, MusicVisualizerConfig config) {
        if (!config.showLyrics) return "";
        LyricsResult lyrics = snapshot.lyrics();
        return switch (lyrics.status()) {
            case SYNCED -> snapshot.timing() == TimingSource.NONE ? "Lyrics paused: player reports no position"
                    : snapshot.timing() == TimingSource.ESTIMATED ? "Synced lyrics · timing estimated" : "";
            case SEARCHING -> "Finding lyrics…";
            case DISABLED, CANCELLED -> "";
            default -> lyrics.detail();
        };
    }

    private static void drawScrolling(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int width, int color, long now) {
        int textWidth = font.width(text);
        if (textWidth <= width) { graphics.text(font, text, x, y, color, false); return; }
        // Pause at each end, then glide; purely time based so it is frame-rate independent.
        float travel = textWidth - width;
        double cycle = (travel / 22.0) * 2 + 4;
        double t = (now / 1e9) % cycle;
        double moving = travel / 22.0;
        float offset = t < 2 ? 0 : t < 2 + moving ? (float) ((t - 2) * 22) : t < 4 + moving ? travel : (float) (travel - (t - 4 - moving) * 22);
        graphics.enableScissor(x, y - 1, x + width, y + 10);
        graphics.text(font, text, x - Math.round(Math.clamp(offset, 0f, travel)), y, color, false);
        graphics.disableScissor();
    }

    private static void drawSmall(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int color, boolean alignRight) {
        graphics.pose().pushMatrix();
        graphics.pose().translate(x, y);
        graphics.pose().scale(0.75f, 0.75f);
        graphics.text(font, text, alignRight ? -font.width(text) : 0, 0, color, false);
        graphics.pose().popMatrix();
    }

    private static void drawPlayState(GuiGraphicsExtractor graphics, int x, int y, boolean playing, int color) {
        if (playing) {
            for (int row = 0; row < 7; row++) {
                int span = row < 4 ? row + 1 : 7 - row;
                graphics.fill(x, y + row, x + span, y + row + 1, color);
            }
        } else {
            graphics.fill(x, y, x + 2, y + 7, color);
            graphics.fill(x + 3, y, x + 5, y + 7, color);
        }
    }

    private static void drawNote(GuiGraphicsExtractor graphics, int cx, int cy, int color) {
        graphics.fill(cx + 1, cy - 8, cx + 3, cy + 4, color);
        graphics.fill(cx + 3, cy - 8, cx + 7, cy - 6, color);
        graphics.fill(cx - 3, cy + 2, cx + 3, cy + 6, color);
    }

    private static String time(long ms) {
        long seconds = Math.max(0, ms / 1000);
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private static int alpha(int argb, float factor) {
        int a = Math.round(((argb >>> 24) & 255) * Math.clamp(factor, 0f, 1f));
        return a << 24 | (argb & 0xFFFFFF);
    }
}
