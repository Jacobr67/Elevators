package edenmod.mods.elevators;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import net.osaris.alchemist.i.a.c;

import java.util.ArrayList;
import java.util.List;

/** Small "pick a floor" window, shown when a cabin has 3 or more stops (the game's panel and buttons). */
public class StopUI extends net.osaris.alchemist.i.l {
    private static final Color HERE = new Color(0.45f, 1f, 0.45f, 1f);
    private final net.osaris.alchemist.d.c cabin;
    private final List<Float> stops;
    private final int current;
    private c panel, close;
    private final List<c> rows = new ArrayList<>();

    StopUI(net.osaris.alchemist.d.c cabin, List<Float> stops, int current) {
        this.cabin = cabin;
        this.stops = new ArrayList<>(stops);
        this.current = current;
    }

    private static float scale() {
        return Math.min(net.osaris.alchemist.u.n() / 1080.0f * 100.0f, net.osaris.alchemist.u.m() / 1920.0f * 100.0f);
    }

    @Override
    public void c() {
        int n = Math.min(stops.size(), 9);
        float h = 2.2f + n * 0.68f;
        panel = new c("Elevator", 0f, 0f, 5.2f, h);
        panel.texture = net.osaris.alchemist.u.cL;
        panel.alignH = 1; panel.alignV = 1;
        panel.textOffsetY = h - 0.8f;
        rows.clear();
        float y = h / 2f - 1.25f;
        for (int i = n - 1; i >= 0; i--) {                    // top floor first
            String label = (i == 0 ? "Ground" : "Floor " + i) + (i == current ? "   (here)" : "");
            c b = new c(label, 0f, y, 4.4f, 0.6f);
            b.setToButton(false);
            b.alignH = 1; b.alignV = 1;
            if (i == current) b.textColor = HERE;
            rows.add(0, b);
            y -= 0.68f;
        }
        close = new c("Close", 0f, -h / 2f + 0.6f, 2.6f, 0.64f);
        close.setToButton(false);
        close.alignH = 1; close.alignV = 1;
    }

    @Override
    public void a(float f, SpriteBatch sb, ModelBatch mb, float f3, BitmapFont font) {
        if (panel == null) return;
        sb.begin();
        panel.draw(f, sb, mb, f3, font);
        for (c b : rows) b.draw(f, sb, mb, f3, font);
        close.draw(f, sb, mb, f3, font);
        sb.end();
    }

    @Override
    public void b() {}

    @Override
    public boolean touchUp(int x, int y, int pointer, int button) {
        if (button == 0 && panel != null) {
            float s = scale();
            if (close.isInside(x, y, s)) { e(); return true; }
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).isInside(x, y, s)) {
                    e();
                    if (i != current) ElevatorLogic.rideTo(cabin, stops.get(i));
                    return true;
                }
            }
        }
        return net.osaris.alchemist.i.fi.a(x, y, pointer, button) || super.touchUp(x, y, pointer, button);
    }

    @Override
    public boolean mouseMoved(int x, int y) {
        net.osaris.alchemist.i.fi.a(x, y);
        if (panel == null) return false;
        float s = scale();
        close.onHover(x, y, s);
        for (c b : rows) b.onHover(x, y, s);
        return super.mouseMoved(x, y);
    }
}
