# Smart Home Automation & Energy Management System

Course project using Java 21, Spring Boot, Thymeleaf, JDBC and PostgreSQL. All devices and energy readings are simulated; no physical hardware is required.

## Run

1. Install JDK 21 and PostgreSQL, and make Java available through JAVA_HOME or PATH.
2. Start PostgreSQL and create a database named smart_home_simple.
3. On Windows, double-click **Run Smart Home.bat** and enter the PostgreSQL password when prompted. Alternatively run the Maven wrapper with DB_URL, DB_USERNAME and DB_PASSWORD set in your terminal.
4. The default URL is jdbc:postgresql://localhost:5432/smart_home_simple and the default username is postgres. Set DB_URL and DB_USERNAME to override these settings.
5. Open http://localhost:8080. The first registration becomes OWNER; subsequent self-registrations become GUEST.

The PostgreSQL server must be started separately. No credentials or machine-specific database files are included in the repository.

The SQL schema uses additive changes and does not delete existing data.

## Features

- Households, rooms and OWNER / MEMBER / GUEST roles; BCrypt passwords. Owners can grant a guest access to selected devices in the guest's household.
- Two simulated vendor APIs for lights, thermostats, plugs and sensors. Device power, online/offline status, brightness (0–100%) and target temperature (16–30°C) are supported.
- Rooms, nested device groups and scenes; group and scene actions.
- Rules for time, temperature and device ON/OFF/ONLINE/OFFLINE events; enable/disable controls and execution history. Time and temperature checks run approximately every 30 seconds; device events are handled synchronously.
- Manual sensor readings, user-specific threshold subscriptions, private and public alerts, urgency routing and acknowledgement. Unacknowledged warnings older than five minutes are escalated.
- COMFORT, ECO and AWAY energy strategies; current 24-hour estimates and the latest policy estimate per recorded day.

## Seven GoF patterns

| Pattern | Category | Key participants |
|---|---|---|
| Abstract Factory | Creational | DeviceFactory, VendorAFactory, VendorBFactory, VendorFactories |
| Adapter | Structural | SimulatedDevice, DeviceAdapter, VendorPowerDevice, VendorBAdapter, VendorBDevice |
| Composite | Structural | HomeComponent, DeviceLeaf, RoomGroup |
| Command | Behavioral | Action, DevicePowerCommand, Invoker, SimulatedDevice |
| Observer | Behavioral | EventSource, Listener, HomeService |
| Strategy | Behavioral | EnergyPolicy, EnergyContext, ComfortPolicy, EcoPolicy, AwayPolicy, EnergyPolicies |
| Chain of Responsibility | Behavioral | Handler, Alert, CriticalHandler, WarningHandler, InfoHandler |

See [UML and pattern matrix](docs/class-diagram.md) and [runnable scenarios](docs/demo-scenarios.md).

## Verification

With Java 21 configured, run the focused tests (no PostgreSQL needed):

```powershell
.\mvnw.cmd '-Dtest=HomeControllerTest,DesignPatternsTest,HomeServiceDeviceEventTest,HomeServiceSubscriptionTest,HomeServiceEnergyPolicyTest' test
```

Latest verified focused run: 28 tests, 0 failures, 0 errors. The PostgreSQL integration test and browser walkthrough were not rerun in that verification. Use a dedicated test database when running integration tests; inspect its setup before running the full suite.

## Scope and limitations

- Sensor readings are entered manually; automatic live generation and browser polling are not implemented.
- Guest grants are device-level, not independent room grants; existing self-registered guests have no grants by default. Household isolation is not comprehensive for all dashboard data and operations.
- Monitoring subscriptions are user-specific but match reading type globally, not a specific sensor. Public alerts remain shared. Critical private alerts additionally reach owner accounts assigned to the subscriber's household.
- Room-wide ON uses Composite; nested database groups are traversed with recursive SQL. Fault details are stored and reported through alerts rather than a dedicated device-table column.
- Daily energy reports are estimates, not measured consumption. Historical estimates created before calculation changes are not recalculated. Scheduling supports daily time and temperature conditions, not arbitrary weekday calendars.