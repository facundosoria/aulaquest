# generic-countdown-timer

Relative countdown or absolute deadline with quiet ticks and a single expiry announcement.

| Input/model/output              | Default         | Meaning                                                                                                                                       |
| ------------------------------- | --------------- | --------------------------------------------------------------------------------------------------------------------------------------------- |
| durationSeconds                 | 0               | Initial relative seconds, ignored when endsAt is present                                                                                      |
| endsAt                          | null            | Date or ISO string with explicit time zone; cannot be paused                                                                                  |
| autoStart                       | true            | Begin ticking automatically                                                                                                                   |
| showPauseControl                | true            | Show/hide relative pause controls (issue #144)                                                                                                |
| format                          | clock           | clock: MM:SS; compact: days/hours, hours or rounded-up minutes; duration: HH:MM:SS with a day prefix when needed (`02:14:09`, `1 d 03:20:11`) |
| size                            | md              | sm / md / lg: padding, gap, icon and time font of the chip                                                                                    |
| paused                          | false           | Relative pause state; two-way model                                                                                                           |
| tick                            | output number   | Remaining seconds after a tick                                                                                                                |
| restart()                       | method          | Explicitly configure a fresh countdown from current inputs                                                                                    |
| expired                         | output void     | Once per configured countdown at zero                                                                                                         |
| label                           | Tiempo restante | Accessible timer name                                                                                                                         |
| expiredLabel                    | Tiempo agotado  | Expiry announcement                                                                                                                           |
| pauseLabel / resumeLabel        | Pausar / Seguir | Control labels                                                                                                                                |
| dayUnit / hourUnit / minuteUnit | d / h / min     | Localized compact units; dayUnit is also the duration day prefix                                                                              |

showPauseControl hides the relative pause button without changing the external paused model. Absolute deadlines always omit them and recompute remaining time from Date.now on each tick, including after a background-tab delay. Invalid or past deadlines expire at zero. An absent, zero, negative or nonfinite relative duration is idle and never emits expired. Relative critical state begins below ten percent of the initial duration; deadlines become critical at one day remaining.

Relative durationSeconds and autoStart are initial configuration values, preserving existing consumers that recalculate secondsLeft from Date.now during parent renders. Changing them does not reset time or urgency. Changing endsAt, or calling restart(), explicitly configures a fresh countdown using the current inputs and resets expiry state. Intervals are cleared before reconfiguration, at expiry and on destroy. autoStart=false leaves the configured value visible without ticking or emitting expiry. With relative pause enabled the interval keeps running without decrementing.

The timer has aria-live=off. A separate status region changes only on expiry. Unit tests cover deadlines, pause, hidden controls, invalid dates, reconfiguration and interval cleanup.

```html
<generic-countdown-timer [durationSeconds]="60" [(paused)]="isPaused" (expired)="submit()" />
<generic-countdown-timer [endsAt]="deadline()" format="compact" label="Closes in" />
<generic-countdown-timer [endsAt]="auctionEnd()" format="compact" size="lg" />
```
