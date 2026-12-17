package edu.smarthome.web;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
@TestPropertySource(properties = "spring.task.scheduling.enabled=false")
class PostgresIntegrationTest {

  @Autowired
  JdbcTemplate db;

  @Autowired
  HomeService service;

  @Test
  void completeHomeWorkflowPersistsAndReadsPostgresRows() {
    assertEquals(
      "smart_home_simple",
      db.queryForObject("SELECT current_database()", String.class)
    );

    service.addHousehold("IT Household", "Integration Test Address");
    long householdId = db.queryForObject(
      "SELECT id FROM households WHERE name='IT Household' ORDER BY id DESC LIMIT 1",
      Long.class
    );

    service.register(
      "IT Owner",
      "it-owner@example.invalid",
      "temporary-password",
      "OWNER",
      householdId
    );
    Map<String, Object> user = service.login(
      "it-owner@example.invalid",
      "temporary-password"
    );
    assertNotNull(user);
    assertEquals("OWNER", user.get("role"));

    service.addRoom("IT Living Room", "Ground", householdId);
    long roomId = db.queryForObject(
      "SELECT id FROM rooms WHERE name='IT Living Room' ORDER BY id DESC LIMIT 1",
      Long.class
    );

    service.addDevice("IT Light", "LIGHT", "Vendor A", roomId);
    service.addDevice("IT Sensor", "SENSOR", "Vendor B", roomId);
    long lightId = db.queryForObject(
      "SELECT id FROM smart_devices WHERE name='IT Light' ORDER BY id DESC LIMIT 1",
      Long.class
    );
    long sensorId = db.queryForObject(
      "SELECT id FROM smart_devices WHERE name='IT Sensor' ORDER BY id DESC LIMIT 1",
      Long.class
    );

    service.toggleDevice(lightId);
    assertTrue(
      db.queryForObject(
        "SELECT is_on FROM smart_devices WHERE id=?",
        Boolean.class,
        lightId
      )
    );

    service.setDeviceOnline(lightId, false, "Integration test offline");
    assertFalse(
      db.queryForObject(
        "SELECT is_online FROM smart_devices WHERE id=?",
        Boolean.class,
        lightId
      )
    );
    service.setDeviceOnline(lightId, true, "");
    assertTrue(
      db.queryForObject(
        "SELECT is_online FROM smart_devices WHERE id=?",
        Boolean.class,
        lightId
      )
    );

    service.createGroup("IT Child Group", roomId);
    service.createGroup("IT Parent Group", roomId);
    long childGroup = db.queryForObject(
      "SELECT id FROM device_groups WHERE name='IT Child Group' ORDER BY id DESC LIMIT 1",
      Long.class
    );
    long parentGroup = db.queryForObject(
      "SELECT id FROM device_groups WHERE name='IT Parent Group' ORDER BY id DESC LIMIT 1",
      Long.class
    );
    service.addDeviceToGroup(childGroup, lightId);
    service.addGroupToGroup(parentGroup, childGroup);
    service.runGroup(parentGroup, true);
    assertTrue(
      db.queryForObject(
        "SELECT is_on FROM smart_devices WHERE id=?",
        Boolean.class,
        lightId
      )
    );

    service.createScene("IT Scene", "Integration test scene");
    long sceneId = db.queryForObject(
      "SELECT id FROM scenes WHERE name='IT Scene' ORDER BY id DESC LIMIT 1",
      Long.class
    );
    service.addSceneDevice(sceneId, lightId, false);
    service.runScene(sceneId);
    assertFalse(
      db.queryForObject(
        "SELECT is_on FROM smart_devices WHERE id=?",
        Boolean.class,
        lightId
      )
    );

    service.addRule("IT Rule", "ALWAYS", "TURN_ON_ALL");
    long ruleId = db.queryForObject(
      "SELECT id FROM automation_rules WHERE name='IT Rule' ORDER BY id DESC LIMIT 1",
      Long.class
    );
    service.runRule(ruleId);
    assertEquals(
      1,
      db.queryForObject(
        "SELECT COUNT(*) FROM automation_history WHERE rule_id=? AND result='SUCCESS'",
        Integer.class,
        ruleId
      )
    );

    service.addSubscription("IT Hot Alert", "TEMPERATURE", 30, "GT", "WARNING", ((Number) user.get("id")).longValue());
    service.addReading(sensorId, "TEMPERATURE", 37.5);
    assertTrue(
      db.queryForObject(
        "SELECT COUNT(*) FROM sensor_readings WHERE device_id=? AND reading_value=37.5",
        Integer.class,
        sensorId
      ) > 0
    );
    assertTrue(
      db.queryForObject(
        "SELECT COUNT(*) FROM alerts WHERE message LIKE '%IT Hot Alert%'",
        Integer.class
      ) > 0
    );

    service.addAlert("IT acknowledge me", "WARNING");
    long alertId = db.queryForObject(
      "SELECT id FROM alerts WHERE message='IT acknowledge me' ORDER BY id DESC LIMIT 1",
      Long.class
    );
    service.acknowledgeAlert(alertId, ((Number) user.get("id")).longValue());
    assertEquals(
      "ACKNOWLEDGED",
      db.queryForObject(
        "SELECT status FROM alerts WHERE id=?",
        String.class,
        alertId
      )
    );

    service.setPolicy("ECO");
    assertTrue(
      db.queryForObject(
        "SELECT COUNT(*) FROM energy_records WHERE policy='ECO'",
        Integer.class
      ) > 0
    );

    Map<String, Object> dashboard = service.dashboard();
    assertTrue(((Number) dashboard.get("households")).intValue() > 0);
    assertTrue(((Number) dashboard.get("smart_devices")).intValue() >= 2);
  }

  @Test
  void rejectsNestedGroupCycles() {
    service.createGroup("IT Cycle A", 0);
    service.createGroup("IT Cycle B", 0);
    long a = db.queryForObject(
      "SELECT id FROM device_groups WHERE name='IT Cycle A' ORDER BY id DESC LIMIT 1",
      Long.class
    );
    long b = db.queryForObject(
      "SELECT id FROM device_groups WHERE name='IT Cycle B' ORDER BY id DESC LIMIT 1",
      Long.class
    );
    service.addGroupToGroup(a, b);
    assertThrows(IllegalArgumentException.class, () ->
      service.addGroupToGroup(b, a)
    );
  }
}
