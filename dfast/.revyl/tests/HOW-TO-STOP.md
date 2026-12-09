# How to stop a Revyl test run

`revyl test cancel` takes the **task id**, not the test name and not the test
definition id. The task id is the `taskId` value in the report URL that
`revyl test run` prints, and it is also the `task_id` in the run's JSON output.

    revyl test cancel <task_id>

Worked example, the sc-probe run of 2026-12-09 04:19:

    revyl test cancel cedb113c-9128-43bc-a073-d550fdc7c910

The command answers "Test cancellation requested", and `revyl test status
<name>` shows `cancelled` a few seconds later. `revyl device list` then shows
no active session. A stuck run stops billing at that point.

What does not work, and what each answers:

- `revyl test cancel sc-probe` - "Test execution not found". The name is not an id.
- `revyl test cancel ffd11c11-2b31-4abc-978c-d24feb7e2096` - same error. That is
  the test definition id, a different id space.
- `revyl agent stop` - 404. Unrelated id space.
- The report page in the browser can show its Stop button disabled with
  "Session cannot be stopped". The CLI cancel still works from the task id.

`revyl device stop --session-id <id>` also ends a session, but only cancel ends
the test itself, so prefer cancel.

## Always set a timeout

`revyl test run` defaults to `--timeout 3600` seconds. A step that hangs then
costs up to an hour of device minutes. Pass `-t` explicitly, for example:

    revyl test run sc-probe --build-id <id> -t 420 --no-wait

A stuck instruction step is what happened on 2026-12-09: the run sat on step 2
for 7 minutes and was cancelled by hand, 9 device minutes spent.
