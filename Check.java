import java.util.*;
public class Check {
  public static void main(String[] args) {
    List<Map<String, Object>> stored = new ArrayList<>();
    Map<String, Object> item = new HashMap<>();
    item.put("name", "Old Record");
    item.put("email", "old@example.com");
    item.put("mobile", "9876543210");
    item.put("date", "2020-01-01");
    item.put("time", "10:00");
    item.put("message", "This should remain visible");
    item.put("role", "admin");
    item.put("source", "patient-appointment");
    item.put("createdAt", "2020-01-01T00:00:00.000Z");
    stored.add(item);

    List<Map<String, Object>> valid = new ArrayList<>();
    for (Map<String, Object> record : stored) {
      if (record != null && "patient-appointment".equals(record.get("source"))) {
        Object name = record.get("name");
        Object email = record.get("email");
        Object date = record.get("date");
        Object time = record.get("time");
        if (name != null && email != null && date != null && time != null) {
          valid.add(record);
        }
      }
    }

    System.out.println(valid.size());
    System.out.println(valid.get(0).get("name"));
  }
}
