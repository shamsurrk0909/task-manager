package model;

/** Manual YYYY-MM-DD validation (month lengths and leap years are checked by hand). */
public final class DateUtil {
    private DateUtil() { }

    public static boolean isLeapYear(int year) {
        return (year % 4 == 0 && year % 100 != 0) || year % 400 == 0;
    }

    public static int daysInMonth(int year, int month) {
        switch (month) {
            case 1: case 3: case 5: case 7: case 8: case 10: case 12:
                return 31;
            case 4: case 6: case 9: case 11:
                return 30;
            case 2:
                return isLeapYear(year) ? 29 : 28;
            default:
                return 0;
        }
    }

    /** True only for a real calendar date written exactly as YYYY-MM-DD. */
    public static boolean isValidDate(String text) {
        if (text == null || text.length() != 10 || text.charAt(4) != '-' || text.charAt(7) != '-') {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (i == 4 || i == 7) {
                continue;
            }
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        int year = Integer.parseInt(text.substring(0, 4));
        int month = Integer.parseInt(text.substring(5, 7));
        int day = Integer.parseInt(text.substring(8, 10));
        if (year < 1 || month < 1 || month > 12) {
            return false;
        }
        return day >= 1 && day <= daysInMonth(year, month);
    }
}
