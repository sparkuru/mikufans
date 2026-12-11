package android.util;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
public class Log {
    public static final int INFO = 4;
    public static final List<String> messages = Collections.synchronizedList(new ArrayList<>());
    public static final List<String> tags = Collections.synchronizedList(new ArrayList<>());
    public static int i(String tag, String message) { tags.add(tag); messages.add(message); return 0; }
}
