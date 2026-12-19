package com.buddyapps.habittracker.features.habits;

import com.buddyapps.habittracker.core.DateUtils;

import java.util.List;

/** Streak and count logic for habits. */
public final class HabitStreaks {
    private HabitStreaks() {}

    public static int streak(Habit habit, String today) {
        String cursor = today;
        if (!habit.isDoneOn(cursor)) {
            cursor = DateUtils.prevDay(cursor);
        }
        int count = 0;
        // Safety bound to avoid infinite loop on bad data
        for (int i = 0; i < 400; i++) {
            if (habit.isDoneOn(cursor)) {
                count++;
                cursor = DateUtils.prevDay(cursor);
            } else {
                break;
            }
        }
        return count;
    }

    public static int completedDays(Habit habit) {
        return habit.doneDates().size();
    }

    public static int countDoneOn(List<Habit> habits, String day) {
        int count = 0;
        for (Habit h : habits) {
            if (h.isDoneOn(day)) count++;
        }
        return count;
    }
}
