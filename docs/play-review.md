# Access for the Google Play review

Every screen is behind the login, so Play Console asks how to get in (App content → Sign-in
details). The app has a built-in demo for that: a made-up hub (`data/demo/DemoHub.kt`) that answers
inside the app, without any server or network.

Answer **yes, part of the app is restricted**, then add one set of instructions:

- **Name**: `Built-in demo`
- **Username**: `demo@demo.invalid`
- **Password**: `beszel-demo`
- **Any other instructions**:

```text
This app is a client for Beszel, a self-hosted server monitoring hub. It includes a demo hub with sample data: no server, code or location is needed.

Open the app and tap "Try the demo" under "Sign in". All sections are then available.

Or use the login form: Hub URL https://demo.invalid, with the username and password above.

If the app is closed, tap "Try the demo" again.
```

The account is `DemoHub.EMAIL` / `DemoHub.PASSWORD`; it opens nothing but the demo. Keep this page
in step with those constants and with the button's label (`login_demo`).

Google's help pages ask for sign-in details giving access to every feature, and mention neither
for nor against a demo mode. If a review is refused for lack of access, provide a real hub instead:
a public https URL, always on, with an account of its own and nothing sensitive on it.
