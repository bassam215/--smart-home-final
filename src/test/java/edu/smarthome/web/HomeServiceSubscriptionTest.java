package edu.smarthome.web;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.mockito.Mockito.*;

class HomeServiceSubscriptionTest {
  @Test
  void matchingSubscriptionTargetsItsOwner() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    HomeService service = new HomeService(db);
    when(db.queryForList("SELECT * FROM monitoring_subscriptions WHERE enabled=true AND upper(reading_type)=?", "TEMPERATURE"))
        .thenReturn(List.of(Map.of("name", "Heat", "threshold", 30.0, "comparison", "GT", "severity", "WARNING", "user_id", 10L)));
    service.addReading(5L, "TEMPERATURE", 32.0);
    verify(db).update("INSERT INTO alerts(message,severity,user_id) VALUES (?,?,?)",
        "Monitor Heat: TEMPERATURE = 32.0 (threshold GT 30.0)", "WARNING", 10L);
  }

  @Test
  void acknowledgmentIsScopedToRecipientOrPublicAlert() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    new HomeService(db).acknowledgeAlert(12L, 10L);
    verify(db).update("UPDATE alerts SET status='ACKNOWLEDGED' WHERE id=? AND (user_id IS NULL OR user_id=?)", 12L, 10L);
  }
  @Test
  void criticalAlertAlsoReachesOwnersOfRecipientHousehold() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    HomeService service = new HomeService(db);
    when(db.queryForList("SELECT o.id FROM app_users o JOIN app_users u ON o.household_id=u.household_id " +
        "WHERE u.id=? AND o.role='OWNER' AND o.id<>?", Long.class, 10L, 10L)).thenReturn(List.of(2L));
    service.addAlert("Danger", "CRITICAL", 10L);
    verify(db).update("INSERT INTO alerts(message,severity,user_id) VALUES (?,?,?)", "Danger", "CRITICAL", 10L);
    verify(db).update("INSERT INTO alerts(message,severity,user_id) VALUES (?,?,?)", "Danger", "CRITICAL", 2L);
  }

  @Test
  void escalationNotifiesOwnerWithoutDuplicatingOriginalRecipient() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    HomeService service = new HomeService(db);
    when(db.queryForList("UPDATE alerts SET escalated=true,severity='CRITICAL' " +
        "WHERE status='NEW' AND severity='WARNING' AND created_at<CURRENT_TIMESTAMP-INTERVAL '5 minutes' " +
        "RETURNING message,user_id")).thenReturn(List.of(Map.of("message", "Heat", "user_id", 10L)));
    when(db.queryForList("SELECT o.id FROM app_users o JOIN app_users u ON o.household_id=u.household_id " +
        "WHERE u.id=? AND o.role='OWNER' AND o.id<>?", Long.class, 10L, 10L)).thenReturn(List.of(2L));
    service.escalateOldAlerts();
    verify(db).update("INSERT INTO alerts(message,severity,user_id) VALUES (?,?,?)", "Heat", "CRITICAL", 2L);
    verify(db, never()).update("INSERT INTO alerts(message,severity,user_id) VALUES (?,?,?)", "Heat", "CRITICAL", 10L);
  }
}