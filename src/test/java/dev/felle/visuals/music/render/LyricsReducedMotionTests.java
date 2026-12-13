package dev.felle.visuals.music.render;

import dev.felle.visuals.music.config.LyricsAnimationStyle;

/** The final reduced-motion pass must neutralize reveal AND exit motion while retaining fades. */
public final class LyricsReducedMotionTests {
    public static void main(String[] args) {
        LyricsAnimator animator = new LyricsAnimator();
        WordPose pose = new WordPose();
        int cases = 0;
        for (LyricsAnimationStyle style : LyricsAnimationStyle.values()) {
            animator.configure(style, 1.4f, 2);
            for (int since = -200; since <= 1800; since += 40) for (int exit = 0; exit <= 10; exit++) {
                animator.word(pose, since, 3, 4.2, .4f, true);
                animator.exit(pose, exit / 10f, 3);
                float alpha = pose.alpha, glow = pose.glow, highlight = pose.highlight;
                LyricsAnimator.reduceMotion(pose);
                if (pose.x != 0 || pose.y != 0 || pose.z != 0 || pose.rotation != 0 || pose.scale != 1)
                    throw new AssertionError(style + " retained reveal/exit motion at " + since + "/" + exit);
                if (pose.alpha != alpha || pose.glow != glow || pose.highlight != highlight)
                    throw new AssertionError("Reduced motion changed lyric fade or glow");
                cases++;
            }
        }
        System.out.println("Reduced-motion lyric reveal/exit checks passed: " + cases);
    }
}
