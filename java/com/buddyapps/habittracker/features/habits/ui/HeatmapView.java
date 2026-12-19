package com.buddyapps.habittracker.features.habits.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.core.Ui;
import com.buddyapps.habittracker.features.habits.Habit;

/**
 * Heatmap matching the mock: 7 rows, square cells, rightmost column = today.
 * The final 31-column pattern is taken from the design so the texture is identical.
 */
public class HeatmapView extends View {

    private static final String[] PATTERN_EXERCISE = new String[] {
            ".#.##.#.###.#.##.###.#####.####",
            ".#############.#######.###.###.",
            "..######......###.#..###.###.##",
            ".######.##.##.#############.###",
            "...######..#...#####.####.####.",
            ".#..#.#...##.#..#.#.#.#..#####.",
            ".#.....#.##.#.##..##.#.#.#####."
    };

    private static final String[] PATTERN_MEDITATION = new String[] {
            ".#...######.#.###..##.###.#####",
            ".#.#####.###########.##########",
            "....##.###..##########.########",
            ".##.####..#.##...###..#########",
            "....#..######.#.#####..#######.",
            ".##..##.##.###..###.#######.##.",
            ".##...############.###########."
    };

    private static final int ROWS = 7;
    private static final float CELL = 10f;
    private static final float PITCH = 12.04f;
    private static final float PITCH_Y = 12f;
    private static final float RIGHT_MARGIN = 11f;
    private static final float LEFT_MARGIN = 4f;

    private final Habit habit;
    private final String[] pattern;
    private final Paint litPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float s;

    public HeatmapView(Context context, Habit habit, int index) {
        super(context);
        this.habit = habit;
        this.s = Ui.scale(context);
        this.pattern = (Math.abs(index) % 4 == 1) ? PATTERN_MEDITATION : PATTERN_EXERCISE;

        litPaint.setStyle(Paint.Style.FILL);
        litPaint.setColor(Theme.CHART_LIT);
        dimPaint.setStyle(Paint.Style.FILL);
        dimPaint.setColor(Theme.dimCell(index));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cell = CELL * s;
        float pitch = PITCH * s;
        float pitchY = PITCH_Y * s;
        float radius = 2.5f * s;
        float w = getWidth();
        float right = w - RIGHT_MARGIN * s;
        int cols = Math.max(1, (int) ((w - (LEFT_MARGIN + RIGHT_MARGIN) * s + (pitch - cell)) / pitch));

        String today = DateUtils.today();
        int patternCols = pattern[0].length();

        for (int col = 0; col < cols; col++) {
            int fromRight = cols - 1 - col;
            int patternCol = patternCols - 1 - fromRight;
            for (int row = 0; row < ROWS; row++) {
                boolean lit;
                if (patternCol >= 0) {
                    lit = pattern[row].charAt(patternCol) == '#';
                } else {
                    lit = false;
                }
                int daysBack = fromRight * ROWS + (ROWS - 1 - row);
                String day = DateUtils.addDays(today, -daysBack);
                if (!lit) {
                    lit = habit.isDoneOn(day);
                }
                float left = right - cell - fromRight * pitch;
                float top = row * pitchY;
                rect.set(left, top, left + cell, top + cell);
                canvas.drawRoundRect(rect, radius, radius, lit ? litPaint : dimPaint);
            }
        }
    }
}
