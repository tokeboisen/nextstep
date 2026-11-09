# CLAUDE.md – NextStep

NextStep is Toke's running-training project: training plans and definitions that Claude uses to build plans and analyse Garmin activities. Everything in this project – documentation, requirements, code, comments and user-facing text – is written in English.

## Folder structure
- `TrainingParadigme/` – paradigm, rules, workout definitions and the athlete's zones
  - `Training-Paradigme.md` – overall paradigm (based on RunnersConnect): phases, principles, procedure for new plans. **Read first when a plan is built.**
  - `Plan-rules.md` – precise, numbered rules and parameters that the plan engine in Running Coach (Feature-003) builds plans from – *draft*
  - `Feedback-rules.md` – precise, numbered rules and parameters for assessing a completed workout and writing the coach feedback (Feature-012). **Use it whenever a completed workout is assessed or given feedback.** – *draft*
  - `Athlete.md` – personal information: date of birth, sex, PRs, injuries, training constraints
  - `Athlete-zones.md` – the athlete's concrete LT values, heart rate and pace zones, HR zones Z1–Z5
  - `Workouts/` – the definition of each workout type:
    - `Training-Pyramid.md` – the threshold pyramid (threshold)
    - `Training-10-20-30.md` – 10-20-30 (speed)
    - `Training-20x400.md` – 20 × 400 m (threshold)
    - `Training-Tempo.md` – tempo runs (tempo)
    - `Training-LongRun.md` – the long run (long run)
    - `Training-EasyRun.md` – easy runs (easy)
    - `Training-Recovery.md` – recovery days and recovery runs: rest or an optional recovery run; the secondary session is always a recovery run (recovery)
    - `Training-Race.md` – every test race and goal race: one mile, 5 km, 10 km, half marathon, marathon and a distance in whole km up to 100 km (ultra), with distance groups (race) – *draft*
- `ProducktOwner/` – the Event Model project Running Coach (the EventModelling tool): `project.yaml` and one folder per bounded context in `contexts/` with `context.yaml`, `models/` (DSL models and diagrams) and `features/` (features generated from the models)
- `RunningCoach/` – the app (Kotlin, Spring Boot and PostgreSQL), written from the features in `ProducktOwner/`; the plan engine builds training plans from `TrainingParadigme/Plan-rules.md`

## Sources and priority
1. `Athlete-zones.md` – current LT values and concrete zones. Always applies.
   `Athlete.md` – fixed personal information (age is calculated from the date of birth).
2. `Training-Paradigme.md` – how plans are structured.
3. Definition files (`Training-*.md`) – how workout types are performed and assessed.
4. Current program – concrete workouts per week.

## Conventions
- Definition files and the paradigm contain **no concrete numbers**. Levels are given relative to LT pace/LT heart rate. Concrete numbers appear only in `Athlete-zones.md`, `Athlete.md` and the program.
- If a race gives new LT values → update `Athlete-zones.md` once the athlete has approved them (LT is only changed after races).
- If a definition changes → edit only the definition file and update the program so it follows it.
- New workout types that recur across programs → new file `TrainingParadigme/Workouts/Training-<name>.md`.

## When Claude builds a plan
Follow the procedure in `Training-Paradigme.md`. Use workout types from the definition files and values from `Athlete-zones.md`. Training plans are built by the plan engine in Running Coach from `Plan-rules.md`; if a plan needs to change, change the rules or the definitions, not the plan itself.

- **Only defined workouts.** Quality workouts are chosen exclusively from the definition files (`TrainingParadigme/Workouts/Training-*.md`). Claude must not invent workouts or use workout types without a definition file.
- **Speed days:** only workouts of type Speed.
- **Threshold/tempo days:** only workouts of type Threshold or Tempo.
- **Long run days:** only workouts of type Long run.
- **Easy days:** only workouts of type Easy.
- **Recovery days:** only rest or workouts of type Recovery.
- **Pace and heart rate everywhere:** every workout and every step – also in the Activity structure – has both pace and heart rate (from `Athlete-zones.md`).
- The type is stated at the top of each definition file (`**Type:** …`). If no suitable workout exists, Claude proposes a new definition file for approval instead of improvising.

## Fixed rules
- Long runs below LT1; Sunday is easy aerobic volume, not back-to-back.
- When fatigued, cut recovery runs first, then Sunday volume; quality workouts are protected.
- Strength 2 × 20 min/week is fixed.
- Athlete aged 48 and rebuilding: conservative progression, flag early signs of overload.

## When Claude assesses a completed workout
Follow `Feedback-rules.md`. Assess only from the data the workout has (the Garmin summary or what the athlete entered), name what cannot be assessed, and never change or propose LT values from a workout – only from races (Feature-007).
