package edu.smarthome.web;

import edu.smarthome.patterns.abstractfactory.*;

import edu.smarthome.patterns.chain.*;
import edu.smarthome.patterns.command.*;
import edu.smarthome.patterns.common.*;
import edu.smarthome.patterns.composite.*;
import edu.smarthome.patterns.observer.*;
import edu.smarthome.patterns.strategy.*;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class HomeService {

  private final JdbcTemplate db;
  private final EventSource events = new EventSource();
  private final EventSource deviceEvents = new EventSource();
  private final ThreadLocal<Set<Long>> activeEventRules = ThreadLocal.withInitial(HashSet::new);
  private final Invoker invoker = new Invoker();
  private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

  public HomeService(JdbcTemplate db) {
    this.db = db;
    deviceEvents.subscribe(this::evaluateDeviceEvent);
    events.subscribe(new Listener() {
      @Override
      public void onEvent(String event) {
        addAlert(event, "INFO");
      }
    });
  }

  public List<Map<String, Object>> rows(String sql) {
    return db.queryForList(sql);
  }

  public int count(String table) {
    return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
  }

  public void register(
    String name,
    String email,
    String password,
    String role,
    long householdId
  ) {
    String hash = encoder.encode(password);
    db.update(
      "INSERT INTO app_users(name,email,password,role,household_id) VALUES (?,?,?,?,?)",
      name,
      email,
      hash,
      role,
      householdId == 0 ? null : householdId
    );
  }

  @org.springframework.transaction.annotation.Transactional
  public void registerWithPermissions(String name, String email, String password,
      String role, long householdId, List<Long> deviceIds) {
    register(name, email, password, role, householdId);
    if (!"GUEST".equals(role) || householdId == 0 || deviceIds == null) return;
    for (Long deviceId : deviceIds) {
      db.update("INSERT INTO guest_permissions(user_id,device_id) " +
          "SELECT u.id,d.id FROM app_users u JOIN smart_devices d ON d.id=? " +
          "JOIN rooms r ON r.id=d.room_id WHERE u.email=? AND u.household_id=r.household_id " +
          "ON CONFLICT DO NOTHING", deviceId, email);
    }
  }

  public List<Long> allowedGuestDevices(long userId) {
    return db.queryForList("SELECT d.id FROM guest_permissions p " +
        "JOIN app_users u ON u.id=p.user_id JOIN smart_devices d ON d.id=p.device_id " +
        "JOIN rooms r ON r.id=d.room_id WHERE u.id=? AND u.role='GUEST' " +
        "AND u.household_id=r.household_id", Long.class, userId);
  }

  public Map<String, Object> login(String email, String password) {
    List<Map<String, Object>> found = db.queryForList(
      "SELECT * FROM app_users WHERE lower(email)=lower(?)",
      email
    );
    if (found.isEmpty()) return null;
    Map<String, Object> user = found.get(0);
    String saved = (String) user.get("password");
    boolean valid = saved.startsWith("$2")
      ? encoder.matches(password, saved)
      : saved.equals(password);
    if (!valid) return null;
    if (!saved.startsWith("$2")) {
      db.update(
        "UPDATE app_users SET password=? WHERE id=?",
        encoder.encode(password),
        user.get("id")
      );
    }
    return user;
  }

  public void addHousehold(String n, String a) {
    db.update("INSERT INTO households(name,address) VALUES (?,?)", n, a);
  }

  public void addRoom(String n, String f, long h) {
    db.update(
      "INSERT INTO rooms(name,floor_name,household_id) VALUES (?,?,?)",
      n,
      f,
      h == 0 ? null : h
    );
  }

  public void addDevice(String n, String type, String vendor, long room) {
    String t = type.toUpperCase();
    if (!List.of("LIGHT", "THERMOSTAT", "PLUG", "SENSOR").contains(t)) {
      throw new IllegalArgumentException("Unsupported device type");
    }
    SimulatedDevice d = VendorFactories.forVendor(vendor).create(n, t);
    double watts = switch (t) {
      case "LIGHT" -> 10;
      case "THERMOSTAT" -> 80;
      case "PLUG" -> 50;
      default -> 0;
    };
    db.update(
      "INSERT INTO smart_devices(name,type,vendor,room_id,power_watts) VALUES (?,?,?,?,?)",
      d.name(),
      t,
      d.vendor(),
      room == 0 ? null : room,
      watts
    );
  }

  private SimulatedDevice vendorDevice(Map<String, Object> row) {
    return VendorFactories.forVendor((String) row.get("vendor"))
        .create((String) row.get("name"), (String) row.get("type"));
  }

  public void setTemperature(long id, double temperature) {
    if (!Double.isFinite(temperature) || temperature < 16 || temperature > 30)
      throw new IllegalArgumentException("Temperature must be between 16 and 30");
    SimulatedDevice device = vendorDevice(db.queryForMap("SELECT * FROM smart_devices WHERE id=? AND type='THERMOSTAT' AND is_online=true", id));
    device.setTemperature(temperature);
    int updated = db.update(
        "UPDATE smart_devices SET temperature=? WHERE id=? AND type='THERMOSTAT' AND is_online=true",
        device.temperature(), id);
    if (updated == 0) throw new IllegalStateException("Thermostat unavailable");
    events.publish("Device " + id + " temperature set to " + temperature);
  }

  public void setBrightness(long id, int brightness) {
    if (brightness < 0 || brightness > 100)
      throw new IllegalArgumentException("Brightness must be between 0 and 100");
    SimulatedDevice device = vendorDevice(db.queryForMap("SELECT * FROM smart_devices WHERE id=? AND type='LIGHT' AND is_online=true", id));
    device.setBrightness(brightness);
    int updated = db.update(
        "UPDATE smart_devices SET brightness=? WHERE id=? AND type='LIGHT' AND is_online=true",
        device.brightness(), id);
    if (updated == 0) throw new IllegalStateException("Light unavailable");
    events.publish("Device " + id + " brightness set to " + brightness);
  }

  public void toggleDevice(long id) {
    Map<String, Object> d = db.queryForMap(
      "SELECT * FROM smart_devices WHERE id=?",
      id
    );
    if (!((Boolean) d.get("is_online"))) throw new IllegalStateException(
      "Device is offline"
    );
    boolean on = (Boolean) d.get("is_on");
    changePower(id, !on);
    events.publish(d.get("name") + (on ? " turned OFF" : " turned ON"));
  }

  public void setDeviceOnline(long id, boolean online, String fault) {
    boolean previous = Boolean.TRUE.equals(db.queryForObject("SELECT is_online FROM smart_devices WHERE id=?", Boolean.class, id));
    db.update(
      "UPDATE smart_devices SET is_online=?,fault_message=? WHERE id=?",
      online,
      online
        ? null
        : fault == null || fault.isBlank()
          ? "Device unavailable"
          : fault,
      id
    );
    if (!online) addAlert("Device " + id + " is offline: " + fault, "WARNING");
    else events.publish("Device " + id + " is back online");
    if (previous != online) deviceEvents.publish((online ? "DEVICE_ONLINE=" : "DEVICE_OFFLINE=") + id);
  }

  public void turnRoomOn(long roomId) {
    List<Long> changedIds = new ArrayList<>();
    RoomGroup group = new RoomGroup("Room " + roomId);
    for (Map<String, Object> d : db.queryForList(
      "SELECT * FROM smart_devices WHERE room_id=? AND is_online=true",
      roomId
    )) {
      long id = ((Number) d.get("id")).longValue();
      SimulatedDevice device = vendorDevice(d);
      group.add(new DeviceLeaf((String) d.get("name"), device));
      if (!Boolean.TRUE.equals(d.get("is_on"))) changedIds.add(id);
    }
    group.turnOn();
    db.update(
      "UPDATE smart_devices SET is_on=true WHERE room_id=? AND is_online=true",
      roomId
    );
    events.publish("Room " + roomId + " devices turned ON");
    for (Long id : changedIds) deviceEvents.publish("DEVICE_ON=" + id);
  }

  public void createGroup(String name, long roomId) {
    db.update(
      "INSERT INTO device_groups(name,room_id) VALUES (?,?)",
      name,
      roomId == 0 ? null : roomId
    );
  }

  public void addDeviceToGroup(long groupId, long deviceId) {
    db.update(
      "INSERT INTO group_devices(group_id,device_id) VALUES (?,?) ON CONFLICT DO NOTHING",
      groupId,
      deviceId
    );
  }

  public void addGroupToGroup(long parent, long child) {
    if (parent == child) throw new IllegalArgumentException(
      "A group cannot contain itself"
    );
    Integer cycle = db.queryForObject(
      "WITH RECURSIVE descendants(id) AS (" +
        "SELECT child_group_id FROM group_groups WHERE parent_group_id=? " +
        "UNION SELECT gg.child_group_id FROM group_groups gg JOIN descendants d ON gg.parent_group_id=d.id" +
        ") SELECT COUNT(*) FROM descendants WHERE id=?",
      Integer.class,
      child,
      parent
    );
    if (cycle > 0) throw new IllegalArgumentException(
      "This would create a group cycle"
    );
    db.update(
      "INSERT INTO group_groups(parent_group_id,child_group_id) VALUES (?,?) ON CONFLICT DO NOTHING",
      parent,
      child
    );
  }

  public void runGroup(long id, boolean on) {
    List<Map<String, Object>> ds = db.queryForList(
      "WITH RECURSIVE nested_groups(id) AS (" +
        "SELECT ? " +
        "UNION SELECT gg.child_group_id FROM group_groups gg JOIN nested_groups ng ON gg.parent_group_id=ng.id" +
        ") SELECT DISTINCT d.id FROM smart_devices d " +
        "JOIN group_devices gd ON d.id=gd.device_id " +
        "JOIN nested_groups ng ON ng.id=gd.group_id " +
        "WHERE d.is_online=true",
      id
    );
    for (Map<String, Object> d : ds) {
      changePower(((Number) d.get("id")).longValue(), on);
    }
    events.publish("Group " + id + " switched " + (on ? "ON" : "OFF"));
  }

  public void createScene(String name, String description) {
    db.update(
      "INSERT INTO scenes(name,description) VALUES (?,?)",
      name,
      description
    );
  }

  public void addSceneDevice(long scene, long device, boolean on) {
    db.update(
      "INSERT INTO scene_devices(scene_id,device_id,turn_on) VALUES (?,?,?) " +
        "ON CONFLICT(scene_id,device_id) DO UPDATE SET turn_on=EXCLUDED.turn_on",
      scene,
      device,
      on
    );
  }

  public void runScene(long id) {
    for (Map<String, Object> row : db.queryForList(
        "SELECT device_id,turn_on FROM scene_devices WHERE scene_id=? ORDER BY device_id", id)) {
      changePower(((Number) row.get("device_id")).longValue(), Boolean.TRUE.equals(row.get("turn_on")));
    }
    events.publish("Scene " + id + " executed");
  }

  private void evaluateDeviceEvent(String condition) {
    Set<Long> active = activeEventRules.get();
    boolean root = active.isEmpty();
    try {
      for (Map<String, Object> rule : db.queryForList(
          "SELECT * FROM automation_rules WHERE enabled=true AND condition_text=? ORDER BY id", condition)) {
        long id = ((Number) rule.get("id")).longValue();
        if (!active.add(id)) continue;
        try {
          executeAction((String) rule.get("action_text"));
          db.update("INSERT INTO automation_history(rule_id,rule_name,result,details) VALUES (?,?,?,?)",
              id, rule.get("name"), "SUCCESS", "Device event: " + condition);
        } catch (Exception ex) {
          String message = String.valueOf(ex.getMessage());
          db.update("INSERT INTO automation_history(rule_id,rule_name,result,details) VALUES (?,?,?,?)",
              id, rule.get("name"), "FAILED", message.substring(0, Math.min(250, message.length())));
        }
      }
    } finally {
      if (root) activeEventRules.remove();
    }
  }

  private void changePower(long id, boolean on) {
    Map<String, Object> row = db.queryForMap("SELECT * FROM smart_devices WHERE id=?", id);
    if (!Boolean.TRUE.equals(row.get("is_online")) || Boolean.valueOf(on).equals(row.get("is_on"))) return;
    SimulatedDevice device = vendorDevice(row);
    invoker.run(new DevicePowerCommand(device, on));
    int changed = db.update("UPDATE smart_devices SET is_on=? WHERE id=? AND is_online=true AND is_on<>?",
        device.isOn(), id, on);
    if (changed > 0) deviceEvents.publish((on ? "DEVICE_ON=" : "DEVICE_OFF=") + id);
  }

  private void changeAllPower(boolean on) {
    for (Long id : db.queryForList("SELECT id FROM smart_devices WHERE is_online=true" +
        (on ? " AND type<>'SENSOR'" : "") + " ORDER BY id", Long.class)) {
      changePower(id, on);
    }
  }

  public void addRule(String n, String condition, String action) {
    String c = condition.trim().toUpperCase(java.util.Locale.ROOT);
    if (c.startsWith("DEVICE_")) {
      if (!c.matches("DEVICE_(ON|OFF|ONLINE|OFFLINE)=[1-9][0-9]*"))
        throw new IllegalArgumentException("Invalid device event");
      long id = Long.parseLong(c.substring(c.indexOf('=') + 1));
      Integer count = db.queryForObject("SELECT COUNT(*) FROM smart_devices WHERE id=?", Integer.class, id);
      if (count == 0) throw new IllegalArgumentException("Device not found");
    }
    db.update(
      "INSERT INTO automation_rules(name,condition_text,action_text) VALUES (?,?,?)",
      n,
      c,
      action
    );
  }

  public void setRuleEnabled(long id, boolean enabled) {
    db.update("UPDATE automation_rules SET enabled=? WHERE id=?", enabled, id);
  }

  public void runRule(long id) {
    Map<String, Object> rule = db.queryForMap(
      "SELECT * FROM automation_rules WHERE id=?",
      id
    );
    if (!((Boolean) rule.get("enabled"))) return;
    executeAction((String) rule.get("action_text"));
    db.update(
      "INSERT INTO automation_history(rule_id,rule_name,result,details) VALUES (?,?,?,?)",
      id,
      rule.get("name"),
      "SUCCESS",
      "Manually executed"
    );
  }

  private void executeAction(String action) {
    if ("TURN_ON_ALL".equals(action)) {
      changeAllPower(true);
    } else if ("TURN_OFF_ALL".equals(action)) {
      changeAllPower(false);
    } else if (action.startsWith("SCENE:")) {
      runScene(Long.parseLong(action.substring(6)));
    } else if (action.startsWith("GROUP_ON:")) {
      runGroup(Long.parseLong(action.substring(9)), true);
    } else if (action.startsWith("GROUP_OFF:")) {
      runGroup(Long.parseLong(action.substring(10)), false);
    }
  }

  @Scheduled(fixedDelay = 30000)
  public void evaluateRules() {
    escalateOldAlerts();
    List<Map<String, Object>> rules = db.queryForList(
      "SELECT * FROM automation_rules WHERE enabled=true"
    );
    LocalTime now = LocalTime.now().truncatedTo(ChronoUnit.MINUTES);
    for (Map<String, Object> rule : rules) {
      String c = ((String) rule.get("condition_text")).trim().toUpperCase();
      boolean match = false;
      try {
        if (c.equals("ALWAYS")) {
          match = true;
        } else if (c.startsWith("TIME=")) {
          match = now.equals(LocalTime.parse(c.substring(5)));
        } else if (c.startsWith("TEMP_GT=") || c.startsWith("TEMP_LT=")) {
          boolean greater = c.startsWith("TEMP_GT=");
          double threshold = Double.parseDouble(c.substring(8));
          Double value = db.queryForObject(
            "SELECT reading_value FROM sensor_readings WHERE upper(reading_type)='TEMPERATURE' " +
              "ORDER BY recorded_at DESC LIMIT 1",
            Double.class
          );
          match =
            value != null && (greater ? value > threshold : value < threshold);
        }
      } catch (Exception ignored) {}
      if (match) {
        Integer already = db.queryForObject(
          "SELECT COUNT(*) FROM automation_history " +
            "WHERE rule_id=? AND executed_at>=date_trunc('minute',CURRENT_TIMESTAMP)",
          Integer.class,
          rule.get("id")
        );
        if (already == 0) {
          try {
            executeAction((String) rule.get("action_text"));
            db.update(
              "INSERT INTO automation_history(rule_id,rule_name,result,details) VALUES (?,?,?,?)",
              rule.get("id"),
              rule.get("name"),
              "SUCCESS",
              "Automatic condition: " + c
            );
          } catch (Exception ex) {
            db.update(
              "INSERT INTO automation_history(rule_id,rule_name,result,details) VALUES (?,?,?,?)",
              rule.get("id"),
              rule.get("name"),
              "FAILED",
              ex.getMessage()
            );
          }
        }
      }
    }
  }

  public void addReading(long device, String type, double value) {
    db.update(
      "INSERT INTO sensor_readings(device_id,reading_type,reading_value) VALUES (?,?,?)",
      device == 0 ? null : device,
      type.toUpperCase(),
      value
    );
    List<Map<String, Object>> subs = db.queryForList(
      "SELECT * FROM monitoring_subscriptions WHERE enabled=true AND upper(reading_type)=?",
      type.toUpperCase()
    );
    for (Map<String, Object> s : subs) {
      double threshold = ((Number) s.get("threshold")).doubleValue();
      String cmp = (String) s.get("comparison");
      if (
        ("GT".equals(cmp) && value > threshold) ||
        ("LT".equals(cmp) && value < threshold)
      ) {
        addAlert(
          "Monitor " +
            s.get("name") +
            ": " +
            type +
            " = " +
            value +
            " (threshold " +
            cmp +
            " " +
            threshold +
            ")",
          (String) s.get("severity"),
          s.get("user_id") == null ? null : ((Number) s.get("user_id")).longValue()
        );
      }
    }
    if ("TEMPERATURE".equalsIgnoreCase(type) && value > 35) {
      addAlert("High temperature reading: " + value, "WARNING");
    }
  }

  public void addSubscription(String name, String type, double threshold,
      String comparison, String severity, Long userId) {
    db.update(
      "INSERT INTO monitoring_subscriptions(name,reading_type,threshold,comparison,severity,user_id) VALUES (?,?,?,?,?,?)",
      name, type, threshold, comparison, severity, userId
    );
  }

  public List<Map<String, Object>> userSubscriptions(long userId) {
    return db.queryForList("SELECT * FROM monitoring_subscriptions WHERE user_id=? ORDER BY id DESC", userId);
  }

  public List<Map<String, Object>> userAlerts(long userId) {
    return db.queryForList("SELECT * FROM alerts WHERE user_id IS NULL OR user_id=? ORDER BY CASE severity WHEN 'CRITICAL' THEN 0 WHEN 'WARNING' THEN 1 ELSE 2 END, id DESC LIMIT 10", userId);
  }

  public int userActiveAlerts(long userId) {
    return db.queryForObject("SELECT COUNT(*) FROM alerts WHERE status='NEW' AND (user_id IS NULL OR user_id=?)", Integer.class, userId);
  }

  public void addAlert(String message, String severity) {
    addAlert(message, severity, null);
  }

  public void addAlert(String message, String severity, Long userId) {
    String level = severity.toUpperCase(Locale.ROOT);
    if (!List.of("INFO", "WARNING", "CRITICAL").contains(level))
      throw new IllegalArgumentException("Invalid alert severity");
    Handler chain = new CriticalHandler(a -> {
      saveAlert(a, userId);
      notifyHouseholdOwners(a, userId);
    });
    Handler warning = new WarningHandler(a -> saveAlert(a, userId));
    chain.setNextHandler(warning);
    warning.setNextHandler(new InfoHandler(a -> saveAlert(a, null)));
    chain.handle(new Alert(message, level));
  }

  private void saveAlert(Alert alert, Long userId) {
    db.update("INSERT INTO alerts(message,severity,user_id) VALUES (?,?,?)",
        alert.getMessage(), alert.getSeverity(), userId);
  }

  private void notifyHouseholdOwners(Alert alert, Long userId) {
    // Public alerts already reach all users. Private alerts additionally reach owners
    // of the recipient's household, never owners of another household.
    if (userId == null) return;
    for (Long ownerId : db.queryForList(
        "SELECT o.id FROM app_users o JOIN app_users u ON o.household_id=u.household_id " +
        "WHERE u.id=? AND o.role='OWNER' AND o.id<>?", Long.class, userId, userId)) {
      saveAlert(alert, ownerId);
    }
  }

  public void acknowledgeAlert(long id, long userId) {
    db.update("UPDATE alerts SET status='ACKNOWLEDGED' WHERE id=? AND (user_id IS NULL OR user_id=?)", id, userId);
  }

  public void escalateOldAlerts() {
    for (Map<String, Object> row : db.queryForList(
        "UPDATE alerts SET escalated=true,severity='CRITICAL' " +
        "WHERE status='NEW' AND severity='WARNING' AND created_at<CURRENT_TIMESTAMP-INTERVAL '5 minutes' " +
        "RETURNING message,user_id")) {
      Long recipient = row.get("user_id") == null ? null : ((Number) row.get("user_id")).longValue();
      Handler escalation = new CriticalHandler(a -> notifyHouseholdOwners(a, recipient));
      escalation.handle(new Alert((String) row.get("message"), "CRITICAL"));
    }
  }

  public void setPolicy(String policy) {
    EnergyPolicy selected = EnergyPolicies.choose(policy);
    selected.apply(new EnergyContext() {
      @Override
      public void setPowerFactor(double factor) {
        db.update(
            "UPDATE smart_devices SET power_watts=(CASE type " +
            "WHEN 'LIGHT' THEN 10 WHEN 'THERMOSTAT' THEN 80 " +
            "WHEN 'PLUG' THEN 50 ELSE 0 END)*?", factor);
      }

      @Override
      public void turnOffTypes(String... types) {
        for (String type : types) {
          for (Long id : db.queryForList(
              "SELECT id FROM smart_devices WHERE type=? AND is_online=true ORDER BY id",
              Long.class, type)) {
            changePower(id, false);
          }
        }
      }
    });
    double total = currentKwh();
    double baseline = baselineKwh();
    double saved = Math.max(0, baseline - total);
    db.update(
      "INSERT INTO energy_records(policy,total_kwh,saved_kwh) VALUES (?,?,?)",
      selected.name(),
      total,
      saved
    );
  }

  private double currentKwh() {
    Double watts = db.queryForObject(
        "SELECT COALESCE(SUM(power_watts),0) FROM smart_devices WHERE is_on=true AND is_online=true",
        Double.class);
    return watts * 24.0 / 1000.0;
  }

  private double baselineKwh() {
    Double watts = db.queryForObject(
        "SELECT COALESCE(SUM(CASE type WHEN 'LIGHT' THEN 10 WHEN 'THERMOSTAT' THEN 80 " +
        "WHEN 'PLUG' THEN 50 ELSE 0 END),0) FROM smart_devices WHERE is_online=true",
        Double.class);
    return watts * 24.0 / 1000.0;
  }

  public List<Map<String, Object>> dailyEnergyReports() {
    return db.queryForList(
        "SELECT DISTINCT ON (recorded_at::date) recorded_at::date AS day, policy, total_kwh, saved_kwh " +
        "FROM energy_records ORDER BY recorded_at::date DESC, recorded_at DESC, id DESC LIMIT 10");
  }

  public Map<String, Object> dashboard() {
    Map<String, Object> m = new HashMap<>();
    for (String t : List.of(
      "households",
      "app_users",
      "rooms",
      "smart_devices",
      "device_groups",
      "scenes",
      "automation_rules",
      "alerts"
    )) {
      m.put(t, count(t));
    }
    m.put(
      "online",
      db.queryForObject(
        "SELECT COUNT(*) FROM smart_devices WHERE is_online=true",
        Integer.class
      )
    );
    m.put(
      "activeAlerts",
      db.queryForObject(
        "SELECT COUNT(*) FROM alerts WHERE status='NEW'",
        Integer.class
      )
    );
    double baseline = baselineKwh();
    double current = currentKwh();
    m.put("baselineKwh", baseline);
    m.put("todayKwh", current);
    m.put("savedKwh", Math.max(0, baseline - current));
    return m;
  }
}
