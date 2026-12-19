package com.buddyapps.habittracker.features.habits;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Habit model. Streak logic lives in HabitStreaks; persistence in HabitRepository. */
public class Habit {
    public static final int CHART_HEATMAP = 0;
    public static final int CHART_BARS = 1;
    public static final int CHART_LINE = 2;

    public long id;
    public String name;
    public int target;
    public String unit;
    public int chart;
    // progress count per day (yyyy-MM-dd -> count). Done when count >= target.
    public Map<String, Integer> progressByDate;

    public Habit(long id, String name, int target, String unit, int chart) {
        this.id = id;
        this.name = name;
        this.target = target <= 0 ? 1 : target;
        this.unit = unit == null ? "" : unit.trim();
        this.chart = chart;
        if (this.chart < CHART_HEATMAP || this.chart > CHART_LINE) {
            this.chart = CHART_HEATMAP;
        }
        this.progressByDate = new HashMap<String, Integer>();
    }

    public int getCount(String date) {
        Integer v = progressByDate.get(date);
        return v == null ? 0 : v.intValue();
    }

    public boolean isDoneOn(String date) {
        return getCount(date) >= target;
    }

    public void setCount(String date, int count) {
        if (count <= 0) {
            progressByDate.remove(date);
        } else {
            if (count > target) count = target;
            progressByDate.put(date, Integer.valueOf(count));
        }
    }

    public void setDoneOn(String date, boolean done) {
        if (done) {
            setCount(date, target);
        } else {
            setCount(date, 0);
        }
    }

    /** Toggle/increment for today: increments up to target, then resets to 0. */
    public void toggleOrIncrement(String date) {
        int c = getCount(date);
        if (c >= target) {
            setCount(date, 0);
        } else {
            setCount(date, c + 1);
        }
    }

    public Set<String> doneDates() {
        Set<String> out = new HashSet<String>();
        for (Map.Entry<String, Integer> e : progressByDate.entrySet()) {
            if (e.getValue() != null && e.getValue().intValue() >= target) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    public List<String> sortedDatesLimited(int max) {
        List<String> list = new ArrayList<String>(progressByDate.keySet());
        Collections.sort(list);
        if (list.size() > max) {
            list = list.subList(list.size() - max, list.size());
            return new ArrayList<String>(list);
        }
        return list;
    }
}
