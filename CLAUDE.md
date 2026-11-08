# CLAUDE.md – NextStep

NextStep is Toke's running-training project: training plans and definitions that Claude uses to build plans and analyse Garmin activities. Everything in this project – documentation, requirements, code, comments and user-facing text – is written in English.

## Folder structure
- `TrainingParadigme/` – paradigm, definitions and the athlete's zones
  - `Training-Paradigme.md` – overall paradigm (based on RunnersConnect): phases, principles, procedure for new plans. **Read first when a plan is built.**
  - `Training-Pyramid.md` – definition of the threshold pyramid (threshold)
  - `Training-10-20-30.md` – definition of 10-20-30
  - `Training-20x400.md` – definition of 20 × 400 m (threshold)
  - `Training-Tempo.md` – definition of tempo runs (tempo)
  - `Training-LongRun.md` – definition of the long run (long run)
  - `Training-EasyRun.md` – definition of easy runs (easy), incl. the secondary workout
  - `Training-Recovery.md` – definition of recovery days: rest or an optional morning run (recovery)
  - `Training-MileTest.md` – definition of the mile test (speed day, updates zones)
  - `Training-5KTest.md` – definition of the 5 km test (race week)
  - `Training-Race.md` – definition of test races and goal races over 5 km, 10 km, half marathon and a manual distance (race) – *draft*
  - `Plan-rules.md` – precise, numbered rules and parameters that the plan engine in Running Coach (Feature-003) builds plans from – *draft*
  - `Athlete.md` – personal information: date of birth, sex, PRs, injuries, training constraints
  - `Athlete-zones.md` – the athlete's concrete LT values, heart rate and pace zones, Garmin zones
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
- If a test or threshold workout gives new LT values → update `Athlete-zones.md`.
- If a definition changes → edit only the definition file and update the program so it follows it.
- New workout types that recur across programs → new file `TrainingParadigme/Training-<name>.md`.

## When Claude builds a plan
Follow the procedure in `Training-Paradigme.md`. Use workout types from the definition files and values from `Athlete-zones.md`. Training plans are built by the plan engine in Running Coach from `Plan-rules.md`; if a plan needs to change, change the rules or the definitions, not the plan itself.

- **Only defined workouts.** Quality workouts are chosen exclusively from the definition files (`TrainingParadigme/Training-*.md`). Claude must not invent workouts or use workout types without a definition file.
- **Speed days:** only workouts of type Speed.
- **Threshold/tempo days:** only workouts of type Threshold or Tempo.
- **Long run days:** only workouts of type Long run.
- **Easy days:** only workouts of type Easy.
- **Recovery days:** only rest or workouts of type Recovery.
- **Pace and heart rate everywhere:** every workout and every step – also in the Garmin setup – has both pace and heart rate (from `Athlete-zones.md`). The field set as the target in Garmin is marked; the other is a check.
- The type is stated at the top of each definition file (`**Type:** …`). If no suitable workout exists, Claude proposes a new definition file for approval instead of improvising.

## Fixed rules
- Long runs below LT1; Sunday is easy aerobic volume, not back-to-back.
- When fatigued, cut morning runs first, then Sunday volume; quality workouts are protected.
- Strength 2 × 20 min/week is fixed.
- Athlete aged 48 and rebuilding: conservative progression, flag early signs of overload.
