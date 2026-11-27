package parser;

import model.DateUtil;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offline TaskParser. Understands: today, tomorrow, day after tomorrow, next week,
 * "in N days/weeks", weekday names, ordinal days ("the 1st"), ISO dates, and
 * recurrence words ("every month", "weekly", "every monday").
 */
public class RuleBasedTaskParser implements TaskParser {
    private static final String[] WEEKDAYS =
            {"monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"};
    private static final String WEEKDAY_ALT = String.join("|", WEEKDAYS);

    private static final Pattern ISO = Pattern.compile("\\b(\\d{4}-\\d{2}-\\d{2})\\b");
    private static final Pattern IN_N = Pattern.compile("\\bin\\s+(\\d+)\\s+(day|days|week|weeks)\\b");
    private static final Pattern ORDINAL = Pattern.compile("\\b(\\d{1,2})(?:st|nd|rd|th)\\b");
    private static final Pattern WEEKDAY = Pattern.compile("\\b(" + WEEKDAY_ALT + ")\\b");
    private static final Pattern EVERY =
            Pattern.compile("\\b(?:every|each)\\s+(day|week|month|year|" + WEEKDAY_ALT + ")\\b");
    private static final Pattern ADVERB = Pattern.compile("\\b(daily|weekly|monthly|yearly)\\b");

    @Override
    public ParsedTask parse(String text, String today) {
        String original = text == null ? "" : text.trim();
        String lower = original.toLowerCase(Locale.ROOT);
        LocalDate base = LocalDate.parse(today);

        String recurrence = findRecurrence(lower);
        String dueDate = findDueDate(lower, base, recurrence);
        String title = cleanTitle(original);
        return new ParsedTask(title, original, dueDate, recurrence);
    }

    private String findRecurrence(String lower) {
        Matcher m = EVERY.matcher(lower);
        if (m.find()) {
            return "every " + m.group(1);
        }
        m = ADVERB.matcher(lower);
        if (m.find()) {
            switch (m.group(1)) {
                case "daily": return "every day";
                case "weekly": return "every week";
                case "monthly": return "every month";
                default: return "every year";
            }
        }
        return null;
    }

    private String findDueDate(String lower, LocalDate base, String recurrence) {
        Matcher m = ISO.matcher(lower);
        if (m.find() && DateUtil.isValidDate(m.group(1))) {
            return m.group(1);
        }
        if (lower.contains("day after tomorrow")) return base.plusDays(2).toString();
        if (lower.contains("tomorrow")) return base.plusDays(1).toString();
        if (lower.contains("today") || lower.contains("tonight")) return base.toString();
        if (lower.contains("next week")) return base.plusDays(7).toString();

        m = IN_N.matcher(lower);
        if (m.find()) {
            int n = Integer.parseInt(m.group(1));
            return base.plusDays(m.group(2).startsWith("week") ? n * 7L : n).toString();
        }
        m = ORDINAL.matcher(lower);
        if (m.find()) {
            return nextDayOfMonth(base, Integer.parseInt(m.group(1)));
        }
        m = WEEKDAY.matcher(lower);
        if (m.find()) {
            return nextWeekday(base, m.group(1));
        }
        if ("every day".equals(recurrence)) {
            return base.toString();
        }
        return null;
    }

    /** The first date on or after base whose day-of-month equals day (skips months that are too short). */
    private String nextDayOfMonth(LocalDate base, int day) {
        if (day < 1 || day > 31) {
            return null;
        }
        YearMonth start = YearMonth.from(base);
        for (int i = 0; i < 24; i++) {
            YearMonth ym = start.plusMonths(i);
            if (day <= ym.lengthOfMonth()) {
                LocalDate candidate = ym.atDay(day);
                if (!candidate.isBefore(base)) {
                    return candidate.toString();
                }
            }
        }
        return null;
    }

    /** The next occurrence of the weekday strictly after base. */
    private String nextWeekday(LocalDate base, String name) {
        int target = 1;
        for (int i = 0; i < WEEKDAYS.length; i++) {
            if (WEEKDAYS[i].equals(name)) {
                target = i + 1; // Monday = 1 ... Sunday = 7
            }
        }
        int diff = (target - base.getDayOfWeek().getValue() + 7) % 7;
        return base.plusDays(diff == 0 ? 7 : diff).toString();
    }

    private String cleanTitle(String original) {
        String t = original;
        t = t.replaceAll("(?i)^\\s*(please\\s+)?(remind me to|remind me|i need to|i have to|don't forget to|dont forget to|remember to)\\s+", "");
        t = t.replaceAll("(?i)\\b(on\\s+)?(the\\s+)?\\d{1,2}(st|nd|rd|th)\\b(\\s+of)?", " ");
        t = t.replaceAll("(?i)\\b(every|each)\\s+(day|week|month|year|" + WEEKDAY_ALT + ")\\b", " ");
        t = t.replaceAll("(?i)\\b(daily|weekly|monthly|yearly|today|tonight|tomorrow|day after tomorrow|next week)\\b", " ");
        t = t.replaceAll("(?i)\\bin\\s+\\d+\\s+(days?|weeks?)\\b", " ");
        t = t.replaceAll("(?i)\\b(on\\s+|next\\s+|this\\s+|by\\s+)?(" + WEEKDAY_ALT + ")\\b", " ");
        t = t.replaceAll("\\b\\d{4}-\\d{2}-\\d{2}\\b", " ");
        t = t.replaceAll("\\s+", " ").trim();

        String previous;
        do { // drop dangling connector words such as "pay rent on"
            previous = t;
            t = t.replaceAll("(?i)\\s+(on|by|at|of|the|for|every|each|in|next|this)$", "").trim();
        } while (!t.equals(previous));
        t = t.replaceAll("[\\s.,;:!?-]+$", "");

        if (t.isEmpty()) {
            t = original.trim();
        }
        return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }
}
