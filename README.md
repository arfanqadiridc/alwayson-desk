Alwayson-Desk Java daemon

Overview
- Lightweight Java (JDK 21) background process that exposes a minimal WebSocket API to return system diagnostics.

Build & Run
- Use Apache NetBeans (Ant project already present). Add these files to the project and build.
- To run from the command line (JDK 21 required):

```
java -cp dist/YourJar.jar alwayson.desk.AlwaysonDesk --port=8080 --allow=127.0.0.1,192.168.18.10 --enableShutdown --secret=mySecretValue
```

Options
- `--help`, `-h` : show help and exit.
- `--port=<port>` : port number for the WebSocket server (default 8080).
- `--allow=<host1,host2,...>` : comma-separated allowed client hosts. Defaults to `127.0.0.1`, `::1`, and `localhost`.
- `--enableShutdown` : enables the shutdown/reboot commands.
- `--secret=<value>` : optional shared secret that must be present in shutdown/reboot requests when configured.

WebSocket API
- Connect to `ws://HOST:PORT/` with a WebSocket client.
- Send the text message `getDiagnostics`, `status`, or `ping`.
- Send `shutdown` or `reboot` only when `--enableShutdown` is set and the caller is allowed.
- The server logs events to the console and to `alwayson-desk.log` in the current working directory.
- The server returns pretty-printed JSON so it can be viewed in JSON formatters.

Running as a daemon/service
- Linux (systemd): build a runnable jar and create a unit file `/etc/systemd/system/alwayson-desk.service`:

```
[Unit]
Description=Alwayson Desk WebSocket daemon

[Service]
ExecStart=/usr/bin/java -cp /opt/alwayson-desk/alwayson-desk.jar alwayson.desk.AlwaysonDesk 8080
User=someuser
Restart=on-failure

[Install]
WantedBy=multi-user.target
```

- Windows: use NSSM (https://nssm.cc/) or similar service wrapper to run the jar as a Windows Service. Example NSSM command:

```
nssm install AlwaysonDesk "C:\Program Files\Java\jdk-21\bin\java.exe" -cp "C:\opt\alwayson-desk\alwayson-desk.jar" alwayson.desk.AlwaysonDesk 8080
```

Notes
- This implementation uses a small, hand-written WebSocket handshake and basic frame handling (text frames). It intentionally avoids external dependencies so it integrates into the existing Ant/NetBeans structure without changing the project layout.
- The diagnostics gathering intentionally limits recursion and enumerations to avoid long-running scans. You can extend `Diagnostics` to add OS-specific probes (e.g., use OSHI or native tools) by adding dependencies and expanding the collector.
