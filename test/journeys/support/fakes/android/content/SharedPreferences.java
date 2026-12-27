package android.content;
import fake.Device;
import java.util.HashMap;
import java.util.Map;
/** Preferences of the fake phone. A step can put a value before the app starts. */
public class SharedPreferences {
    final Map<String, Object> values;
    SharedPreferences(String name) { synchronized (Device.now.prefs) { values = Device.now.prefs.computeIfAbsent(name, n -> new HashMap<>()); } }
    public boolean contains(String key) { synchronized (Device.now.prefs) { return values.containsKey(key); } }
}
