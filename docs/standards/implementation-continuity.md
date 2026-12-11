# Implementation Continuity

Owner requirement recorded 2026-11-24. Applies to ongoing implementation goals and their compact/full progress reports across providers.

## Rule

An unfinished goal must never be left stalled with an unexplained empty execution state. Continue available authorized work. When continuation genuinely depends on something external, identify that dependency prominently and explain exactly what resumes work. A progress report is an observation, not implementation progress.

Use one consistent execution state:

| State | Required evidence and behavior |
| --- | --- |
| Working | Execute the next feasible authorized action. Do not end with a promise to work. |
| Waiting for owner action | Present a dedicated Required manual steps section with numbered, self-contained actions, prerequisites, expected result and reply. State why the input is needed and continue independent work. |
| Waiting for owner decision | Present a dedicated Decisions waiting section with context, concrete options, consequences, recommendation and reply. Do not ask again for authorization already granted. |
| Waiting for a job | Identify the exact live process, session or pipeline handle, last verified status and next observation. Poll that handle; a timeout alone does not justify a restart. |
| Blocked externally | Identify the evidenced external condition, why all remaining work depends on it, and the event or intervention that permits resumption. Do not invent owner work or a running job. |
| Paused | Use only after an explicit owner pause request. |
| Complete | Use only after verification proves the entire approved objective. |

Manual instructions are not decisions. A saved capture request, a cable connection or an unlock request belongs in Required manual steps, not an approval table or the Goals table. A source-fact question is also not policy approval. Keep these categories distinct in both the renderer and the controller.

When manual action is pending, a bare No decisions waiting and Nothing running is insufficient. The report must open with Waiting for you and name the outstanding action. If no process is running, say that work is waiting for the named manual action. When a job is pending, show Waiting for followed by that job and its verified state. Never display synthetic activity to conceal an actual stop.

Before ending a turn with an unfinished goal, reconcile the objective, remaining tasks, pending owner requests and answers, external dependencies, actual job handles and native goal state. If authorized work is available, do it. If a genuine blocker exists, report it with a concrete resumption condition and apply the platform's blocked-state rules. A lock, intent, old receipt or status file alone does not prove live work. Preserve the full goal, unrelated edits and native approval provenance.

After an owner reply or a job result, reconcile it immediately, retire fulfilled requests and continue dependent work. A stale blocked/stalled marker must not silently prevent continuation. Repair state only through supported controller APIs and genuine user input; never forge, replay or hand-edit approval records. Repeated unchanged reports must not be emitted as progress.

## Current MileStone Dependency

At this checkpoint, the previous list/details captures are received and compared. The updated Capture APK is installed, and no build, test or pipeline is running. One new Offers-list capture is requested to include filtered references to already-loaded JavaScript assets. The steps are to connect and unlock the phone, reopen MileStone Capture, open Chase, navigate from a card dashboard to Chase Offers, wait for the list, tap Capture once, and reply Captured while keeping USB connected. Do not select an offer or press plus. This is a manual source-input request, not an approval. The live dependency is maintained in docs/todos.md; this dated incident description is evidence, not a permanent request.

## Nexus-Hub Implementation Prompt

```text
Fix unexplained implementation stalls and misleading progress reports in Nexus-Hub. The owner requires continuous execution of feasible authorized work and an explicit explanation whenever work genuinely cannot proceed. Implement and verify the fix; documentation alone is insufficient.

Observed incident: an unfinished MileStone goal displayed Goal Stalled while the canonical report said No decisions waiting and Nothing running. A manual capture was actually pending, but its instructions were buried in Goals or earlier chat. Automatic continuations repeatedly emitted status without advancing implementation. After owner input, work could resume while the native goal still retained a stale blocked marker. Do not assume any one component is the root cause; trace the current implementation.

Required behavior:
1. Reconcile execution state from the full objective, remaining work, pending owner requests and answers, verified job handles and external blockers. An unfinished run must be working, waiting for a named owner action/decision, waiting for a verified job, or blocked on an explicit external condition. Honor explicit pauses and verified completion separately.
2. If feasible authorized work exists, continue it before ending the turn. A plan, promise, heartbeat or repeated status report is not progress. Add an enforceable turn-end/controller check using existing mechanisms where possible, rather than relying only on prose. Never create fake jobs or meaningless work to satisfy the check.
3. Give required manual actions their own prominent section with numbered complete steps, prerequisites, expected result and acknowledgment. Separate them from consequential decisions, approvals and source-fact questions. Keep manual instructions out of Goals and decision tables.
4. Open a waiting report with Waiting for you or Waiting for <job/dependency>, naming the actual outstanding item. A bare No decisions waiting plus Nothing running must not conceal a blocker. A genuine external outage with no runnable handle must be identified honestly, not converted into invented owner action or activity.
5. For job waits, retain the exact handle or pipeline URL, current observed status, observation time and resumption condition. Poll the existing handle. Observation timeout is not process completion and must not trigger blind restarts.
6. Consume genuine owner replies and completed jobs, retire fulfilled requests, reconcile native goal/run state and continue. Prevent stale stalled/blocked markers from suppressing resumed work. Never replay or forge approvals, hand-edit signed records, duplicate a run, or infer consent from elapsed time.
7. Keep the approved objective intact. Preserve measured task counts, evidence provenance, conditional release ETAs, authorization boundaries and the platform's blocked-goal threshold. Do not repeatedly emit unchanged reports as progress.

Investigate the current implementation controller, /implement and /progress dispatchers, status_snapshot.py, status_report.py, progress-reporting.md, status-formats.md, goal/run state handling, turn-end/stop and continuation hooks, answer capture, provider adapters and installed/distributed skill copies. Verify paths and rule ownership in the current checkout; do not assume source, installed copies and supported providers match. Coordinate with existing agents and preserve their edits.

Acceptance coverage must include:
- Available work and no dependency: execution continues instead of ending stalled.
- Pending manual capture: a top-level owner-action banner and numbered steps, no fake decision or job.
- Pending decision: concrete options and a recommendation; prior consent is retained.
- Running process or CI job: current handle and status shown; timeout preserves the handle.
- Genuine external blockage: reason and resumption condition shown even without a live process.
- Owner reply or job completion: fulfilled request disappears, state reconciles and dependent work resumes.
- A genuinely unavailable input is never invented, and a repeated unchanged blocker produces no status-only continuation loop.
- Explicit pause, verified completion and required blocked thresholds remain correct.
- Compact/full reports and supported provider/installed copies convey the same execution state. Counts and ETAs remain measured.

Reproduce the failure, fix its actual owners with the smallest sufficient changes, add regression tests, and exercise the real controller-to-renderer-to-resume flow. Report what was changed, what was verified, any installation or provider gaps, and what remains open. Do not claim global deployment from a source-only change. Follow the repository's existing approval, commit, publication and release boundaries.
```
