package edu.smarthome.web;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.mockito.Mockito.*;

class HomeServiceEnergyPolicyTest {
  @Test
  void ecoUsesOriginalDevicePowerInsteadOfCurrentPower() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    HomeService service = new HomeService(db);
    when(db.queryForObject("SELECT COALESCE(SUM(power_watts),0) FROM smart_devices WHERE is_on=true AND is_online=true", Double.class)).thenReturn(60.0);
    when(db.queryForObject("SELECT COALESCE(SUM(CASE type WHEN 'LIGHT' THEN 10 WHEN 'THERMOSTAT' THEN 80 " +
        "WHEN 'PLUG' THEN 50 ELSE 0 END),0) FROM smart_devices WHERE is_online=true", Double.class)).thenReturn(80.0);
    service.setPolicy("ECO");
    service.setPolicy("ECO");
    verify(db, times(2)).update("UPDATE smart_devices SET power_watts=(CASE type " +
        "WHEN 'LIGHT' THEN 10 WHEN 'THERMOSTAT' THEN 80 " +
        "WHEN 'PLUG' THEN 50 ELSE 0 END)*?", 0.75);
  }
  @Test
  void dailyReportReturnsOnlyLatestEstimatePerDay() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    HomeService service = new HomeService(db);
    service.dailyEnergyReports();
    verify(db).queryForList("SELECT DISTINCT ON (recorded_at::date) recorded_at::date AS day, policy, total_kwh, saved_kwh " +
        "FROM energy_records ORDER BY recorded_at::date DESC, recorded_at DESC, id DESC LIMIT 10");
  }
}