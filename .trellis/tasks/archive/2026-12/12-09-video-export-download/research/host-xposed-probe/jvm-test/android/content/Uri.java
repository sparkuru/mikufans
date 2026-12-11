package android.content;

public class Uri {
    private final String value;

    private Uri(String value) {
        this.value = value;
    }

    public static Uri parse(String value) {
        return new Uri(value);
    }

    public String getScheme() {
        int split = value == null ? -1 : value.indexOf(':');
        return split < 0 ? null : value.substring(0, split);
    }

    @Override
    public String toString() {
        return value;
    }
}
