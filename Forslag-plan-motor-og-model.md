# Forslag: plan-motor, regelfil og ændringer i modellen

*Udkast 8. november 2026. Svarer på punkt 1–5 og 8 i gennemgangen af, hvad der mangler i NextStep. Intet i modellen, koden eller `TrainingParadigme/` er ændret endnu.*

Tal mærket *(5k-2026)* er udledt af det nuværende program og er forslag til startværdier, ikke besluttede regler.

---

## 1. Plan-motoren (Feature-003)

### Ja til en regelfil ved siden af paradigmet

Det er en god idé. I dag blandes tre slags viden, og de har brug for hver sin fil:

| Fil | Indhold | Læses af |
|---|---|---|
| `Training-Paradigme.md` | **Hvorfor:** principper, faser og filosofi. Som i dag. | Mennesker og Claude |
| `Plan-regler.md` (ny) | **Hvad:** præcise, nummererede regler (`R-01`, `R-02` …) og parametertabeller, som algoritmen følger. Ingen prosa, der kan læses på to måder. | Plan-motoren, tests og Claude |
| `Training-*.md` | **Hvordan:** udførelsen af den enkelte pastype, med en fast tabel over varianter, som motoren vælger fra. | Atleten, Claude og plan-motoren |

Regelfilen skal følge de samme konventioner som resten af `TrainingParadigme/`:
- **Ingen konkrete atlet-tal.** Alt er relativt til LT-pace, LT-puls og ugevolumen. Atletens tal står kun i profilen.
- **Hver regel har et ID**, som koden og testene henviser til, ligesom element-ID'erne i modellen (`CMD-01`).
- **Når en regel ændres**, rettes regelfilen først og derefter koden. Det er samme princip som "modellen er kilden" i EventModelling.
- **Feature-003 henviser til regelfilen** i stedet for at gentage reglerne. Featurens egne regler handler om, *hvornår* der beregnes. Regelfilen handler om, *hvad* der beregnes.

Parametrene kunne også ligge i en YAML-fil, som motoren læser direkte. Det undgår, at regelfil og kode glider fra hinanden, men gør regelfilen sværere at læse. Jeg anbefaler Markdown med tabeller til at starte med og tests, der henviser til regel-ID'erne.

### Model for algoritmen

Motoren kører i otte trin. Trin 1–3 er CMD-02 "Plan blocks and weeks", og trin 4–8 er CMD-01 "Calculate workouts".

**Input:** primært mål (distance og dato), testløb, Plan start, zoner (LT-pace og LT-puls), ugentlig distance, tilgængelige dage med fokus og skadestatus (ny, se punkt 4).

#### Trin 1: Horisont
- Antal uger = fra Plan start til og med målugen. Mindst 4 uger (findes allerede).

#### Trin 2: Faser og blokke
- Planen deles i **blokke på 4 uger: 3 belastningsuger og 1 deload-uge** *(5k-2026: uge 1–4, 5–8, 9–12)*.
- Blokkene tælles **baglæns fra målugen**. Sidste blok er altid **skarpning** og slutter med **race-ugen**, som erstatter blokkens deload.
- Blokkene før er **generel fase**. Overskydende uger (antal uger, der ikke går op i 4) lægges forrest som **indkøring** uden deload.
- Skadestatus "Returning" eller en atlet over 45 år giver blokke på **3 uger (2 + 1)**. Paradigmet siger deload hver 3.–4. uge.
- **"Run longer"** har ingen skarpning og ingen race-uge. Alle blokke er generelle.

> **Beslutning:** Paradigmet siger, at den racespecifikke fase er 6–8 uger. 5k-2026 har kun 4 uger (blok 3). Skal skarpningen være 1 blok (som 5k-2026) eller 2 blokke (som paradigmet), når planen er 12 uger eller længere?

#### Trin 3: Ugevolumen
Volumen tæller ikke morgenløb (allerede besluttet).

| Regel | Forslag | 5k-2026 |
|---|---|---|
| Startvolumen | Ugentlig distance fra profilen | 31 km |
| Stigning pr. belastningsuge | højst +10 %; konservativ profil højst +7 % | +8 til +11 % |
| Deload-uge | −20 % af ugen før | −14 til −24 % |
| Efter deload | Samme volumen som sidste belastningsuge | 35 → 35, 42 → 39 |
| Loft | Startvolumen × 1,4, og højst distancens loft (se tabel) | 31 → 43 (× 1,39) |
| Race-uge | 75 % af højeste uge | 32 af 43 |
| "Run longer" | Samme stigning, loft × 1,4, ingen race-uge | – |

Distancens loft er en parametertabel i regelfilen (5 km, 10 km, halvmaraton) med tal, du skal sætte.

#### Trin 4: Ugens dage
- Ugedagenes fokus kommer fra profilen (Feature-002 CMD-03): Speed, Threshold/Tempo, Long run, Easy eller Recovery. **Motoren vælger ikke dage.** Reglen om højst to kvalitetspas, aldrig på hinanden følgende dage, er allerede håndhævet i Feature-002.
- Testløb og målløb tager pladsen for kvalitetspasset (findes allerede).

#### Trin 5: Ugevolumen fordelt på dagene
1. **Long run** = 25–30 % af ugevolumen *(5k-2026: 23 % → 28 %)*. Den stiger højst 1 km pr. belastningsuge og har et loft pr. distance (parameter). I deload-ugen er den kortere.
2. **Kvalitetspas** får den distance, den valgte variant giver, inklusive opvarmning og nedløb (trin 7).
3. **Easy-dage** deler resten ligeligt, med et minimum (f.eks. 3 km). Er resten for lille, skæres long run og easy-dagene ned, og kvalitetspasset bliver beskyttet (paradigmet).
4. **Recovery-dage** er hvile eller et valgfrit morgenløb, som ikke tæller med.

#### Trin 6: Valg af pas
- Hver dag får et pas af **den type, dagens fokus har**, valgt blandt definitionsfilerne (findes allerede som regel).
- **Rotation:** Hvis der er flere definitioner af samme type, roteres de i fast rækkefølge. Threshold/Tempo-dagen har i dag tre definitioner: pyramide → tempo → 20 × 400 *(5k-2026)*.
- **Variant ud fra ugens rolle:** Hver definitionsfil får en fast tabel, *Varianter*, med en kolonne, der siger, hvornår varianten bruges: `indkøring`, `trin 1`, `trin 2`, `trin 3`, `deload` og `race-uge`. Motoren slår op på ugens rolle. Training-Pyramid.md har allerede næsten den tabel (2-4-6-4-2 til første uge, 2-5-8-5-2 som standard, 2-5-5-2 til deload, 3 × 3′ i race-ugen). 10-20-30 progresserer fra 2 til 3 til 4 serier *(5k-2026)*.
- **Dosering:** Er threshold-arbejdet over cirka 10 % af ugevolumen, vælges den kortere variant (Training-Pyramid.md, Dosering).
- **Skarpning kræver flere definitioner.** Paradigmet beskriver 5 km-skarpning som "800–1200 m @5K-pace med korte jog-pauser", og 10 km som "1–2 km @10K-pace". Ingen af dem har en definitionsfil, så **motoren kan ikke bygge en racespecifik fase, før de er skrevet**. 5k-2026 klarer sig med 10-20-30 og threshold i blok 3.

#### Trin 7: Opvarmning og nedløb
Regelfilen får en fast tabel, *Indpakning*, pr. type. En definitionsfil kan sætte sin egen, som så har forrang.

| Type | Opvarmning | Strides | Nedløb |
|---|---|---|---|
| Speed | 15 min i easy-zonen | 4 × 20″ | 10 min i restitutionszonen |
| Threshold og Tempo | 15 min i easy-zonen | – | 10 min i restitutionszonen |
| Race og test | 15 min i easy-zonen | 4 × 20″ | 10 min i restitutionszonen |
| Long run, Easy og Recovery | – | – | – |

Minutterne er forslag. 5k-2026 skriver "OP + 4×20″ strides + … + NL" uden tider.

#### Trin 8: Pace, puls og kontrol
- Hvert trin får zone, pace og puls fra de aktuelle zoner (findes allerede).
- **Validering til sidst:** højst +10 % pr. uge, højst to kvalitetspas, threshold ≤ 10 %, race-uge og mindst 4 uger. Bryder en uge en regel, skæres der efter prioriteten i paradigmet: morgenløb først, så søndagsvolumen, og kvalitetspas til sidst.

### Ændringer i modellen (Feature-003)
- **AGG-03 Training plan:** Weeks får `Phase` (generel/skarpning) og `Role` (indkøring, belastning, deload, test eller race).
- **AGG-02 Workout:** får `Definition` (hvilken `Training-*.md`) og `Variant`, så hvert pas kan føres tilbage til sin definition.
- **Regler:** De detaljerede regler flyttes til `Plan-regler.md`, og Feature-003 henviser dertil.
- **De to tests, der er slået fra** ("The training plan is created when the first goal is set" og "Run longer uden racespecifik fase og taper"), slås til igen, når trin 1–8 er bygget.

### Rækkefølge
1. Skriv `Plan-regler.md` og tilføj tabellen *Varianter* i definitionsfilerne.
2. Skriv definitioner til skarpningen (5 km-racepace og 10 km-pace) og `Training-Race.md` (punkt 2).
3. Opdatér Feature-003-modellen og generér featuren.
4. Byg motoren. **Testen: Med 5k-2026's input skal motoren give en plan, der ligner 5k-2026.**

---

## 2. Race-definition til testløb

`Training-Race.md` med **Type: Race** dækker alle løb, hvor atleten løber så hurtigt som muligt over en valgt distance: 5 km, 10 km, halvmaraton og manuel distance.

- **Standardformat:** opvarmning + 4 × 20″ strides + løbet + nedløb (som 5 km-testen).
- **Pacing:** Forventet pace er den forudsagte tid fra Feature-006 (VDOT ud fra aktuel LT-pace). Jævn fordeling. Pace styrer første halvdel, derefter følelse.
- **Placering:** Løbet tager pladsen for ugens kvalitetspas. Dagen før er rolig eller hvile (findes allerede som regel).
- **Restitution:** følger tabellen i Training-Recovery.md, som allerede har 10 km og halvmaraton.
- **Vurdering:** Resultatet giver et LT-forslag (Feature-007).

`Training-5KTest.md` kan enten blive en variant i `Training-Race.md` eller blive liggende som den er. Mile-testen er type "Speed (test)" og ligger på speed-dagen, så den bør blive som den er.

---

## 3. Race result: Garmin eller manuelt (Feature-007)

**VIEW-01 "Race result" får to veje til samme Event:**

| Command | Felter | Fører til |
|---|---|---|
| CMD-01 "Record race result" (manuelt) | Distance og Finishing time | AGG-01 Race → EVT-01 "Race result recorded" |
| CMD-05 "Record race result from Garmin activity" (ny) | Garmin activity | EXT-01 "Garmin Connect" → AGG-01 Race (distance, tid og gennemsnitspuls fra aktiviteten) → EVT-01 |

Garmin-listen er den samme som i Feature-004: løb fra de seneste 7 dage.

**Konsekvens, du skal være klar over:** Uden gennemsnitspuls kan der ikke foreslås en ny LT-puls. Et manuelt resultat giver derfor kun en ny LT-pace, og LT-pulsen bliver som den er. Det er sådan, det allerede virker for 5 km og mile. Kun et 10 km- eller halvmaratonresultat fra Garmin kan give en ny LT-puls.

**VIEW-02 "LT proposal"** skal også vise threshold-pas, der er gennemført med en Garmin-aktivitet (Feature-004 AGG-03). I dag viser den kun dem, der er tastet manuelt.

---

## 4. Ny feature: Feature-009 "Manage injury status"

**Bounded context:** Athlete Profile

**Purpose:** Atleten angiver sin skadestatus, så træningsplanen straks tilpasses, og en skade ikke forværres af en plan, der er bygget til fuld form.

### Elementer og flow

| ID | Type | Name | Beskrivelse |
|---|---|---|---|
| VIEW-01 | UI View | Athlete running profile | Viser skadestatus, siden hvornår og en note. Actor: Athlete |
| CMD-01 | Command | Set injury status | Felter: Status, Note |
| AGG-01 | Aggregate | Athlete | Felter: Injury status, Since, Note |
| EVT-01 | Event | Injury status set | Stimulus til Feature-003 SVC-01 (ny EVT-12) |

Flow: VIEW-01 → CMD-01 → AGG-01 → EVT-01. I Feature-003 bliver EVT-01 en ny stimulus (EVT-12 "Injury status set") til SVC-01 "Training plan engine".

### Regler

| Status | Betydning for planen |
|---|---|
| **Healthy** | Fuld plan. |
| **Niggle** (føling) | Speed-pas (Z5) bliver til rolige løb. Threshold og tempo bruger den korteste variant. Long run og ugevolumen stiger ikke. |
| **Returning** (genoptræning) | Første uge kun rolige løb og recovery. Volumen starter ved 60 % af ugen før skaden og stiger højst 10 % pr. uge. Threshold og tempo vender tilbage før speed. Blokke på 3 uger. |
| **Injured** | Intet løb. Alle pas bliver hvile, indtil status ændres. |

Desuden:
- **Undtagelsen i Feature-003:** En ændring af skadestatus genberegner planen **fra i dag**, ikke fra næste mandag. Gennemførte pas ændres aldrig.
- **Since** sættes, når status ændres, og bruges til at beregne genoptræningen.
- Er atleten *Injured* eller *Returning*, så målet ikke længere er realistisk, viser Goals (Feature-006) en advarsel. Målet flyttes ikke automatisk.

### Gherkin-scenarier (udkast)
```gherkin
Scenario: The athlete reports a niggle
  Given the athlete's injury status is "Healthy"
  When the Athlete performs CMD-01 "Set injury status" with Status "Niggle"
  Then EVT-01 "Injury status set" is recorded
  And the training plan is recalculated from today without Speed workouts

Scenario: The athlete is injured
  Given the athlete's injury status is "Niggle"
  When the Athlete performs CMD-01 "Set injury status" with Status "Injured"
  Then EVT-01 "Injury status set" is recorded
  And all workouts from today are rest

Scenario: Completed workouts are kept
  Given the athlete has completed today's workout
  When the Athlete performs CMD-01 "Set injury status" with Status "Injured"
  Then today's completed workout is not changed
```

### Åbne spørgsmål
1. Skal *Injured* udsætte eller fjerne målet, eller kun advare?
2. Hvor længe varer genoptræningen, før status automatisk bliver *Healthy*, eller skal atleten altid selv ændre den?
3. Skal skadestatus kunne foreslås ud fra Garmin-data (f.eks. stigende puls ved samme pace)? Det er "flag tidlige tegn på overbelastning" fra CLAUDE.md.

---

## 5. Felter på atleten (Feature-001 og 002)

Besluttet svar på Feature-001's spørgsmål 2 skal rettes. Det bliver:

| Hvor | Beholdes | Fjernes |
|---|---|---|
| **Athlete** (Feature-001) | Name, Gender, Birthdate, Height, Weight | PR'er, træningsår, skader (afløses af skadestatus i Feature-009) |
| **Running profile** (Feature-002) | LT HR, LT pace, LT1, Max HR, Weekly distance, Available days | Hvilepuls, VO₂max, tid pr. ugedag, udstyr, adgang til løbebane |

> **Beslutning:** Højde og vægt bruges ikke af nogen regel. Skal de også fjernes?

---

## 8. Valgene i Running Coach' README, der ikke er i modellen

README'en har 36 valg, som featurene ikke siger noget om. De falder i fire grupper:
- **Regel:** Forretningsregler, som hører hjemme i modellen.
- **Midlertidig:** Forsvinder, når plan-motoren er bygget.
- **Teknisk:** Implementeringsdetaljer, som bliver i README'en.
- **Beslut:** Kræver en beslutning fra dig.

### Feature-008 og Feature-004 (Garmin)

| # | Valg | Gruppe |
|---|---|---|
| G1 | Kan Garmin ikke nås, når nøglen tjekkes, giver det EVT-03 "Garmin connection failed", og nøglen kasseres. | Regel |
| G2 | En ny nøgle, Garmin afviser, kasseres, og den tidligere forbundne bruges stadig. En ny, Garmin accepterer, afløser den gamle. | Regel |
| G3 | Efter udløbsdatoen viser Garmin-listen "Connect Garmin again" uden at kalde Garmin. Afviser Garmin nøglen senere, gemmes intet Event. | Regel |
| G4 | Kan Garmin ikke nås fra listen eller CMD-03, siger listen det. Atleten kan stadig gennemføre passet uden Garmin. | Regel |
| G5 | "De seneste 7 dage" er i dag og de 6 dage før, efter lokal starttid. Kun Garmins løbetyper tæller. | Regel |
| G6 | CMD-03 til et pas, der allerede er gennemført, afvises. En Garmin-aktivitet kan kun vælges til ét pas. | Regel |
| G7 | Felterne fra Garmin: Effort (RPE 1–10), Feel (5 niveauer), Compliance i %, LT fra aktiviteten og intervaltyperne. | Regel |
| G8 | Nøglen er synlige ASCII-tegn uden mellemrum, højst 1024 tegn. Udløbsdatoen må ikke være passeret. | Regel |
| G9 | LT-forslaget viser kun tastede threshold-pas, ikke dem fra Garmin. | Løses i punkt 3 |

### Feature-003 (træningsplan)

| # | Valg | Gruppe |
|---|---|---|
| P1 | Motoren regner altid ud fra den importerede 5k-2026. | Midlertidig |
| P2 | Stimuli læses i atletens streams. `GET /api/training-plan` lader motoren reagere, før planen vises. | Teknisk |
| P3 | Fra næste mandag: dage før og dage med et gennemført pas beholder deres pas. Uger før beholder Volume og Label. | Regel |
| P4 | Trinenes zone udledes af midten af pace eller puls, fordi de importerede trin ikke har en zone. | Midlertidig |
| P5 | Ved nye zoner beholder et trin sin placering i zonen. Pulstal, der er zonegrænser, følger med. Andre pulstal beholder deres procent af LT-puls. | Regel |
| P6 | Summary, Note, Splits, Target time og Garmin note følger de nye tal. Control rules ændres ikke. | Regel |
| P7 | Testløb bygges efter deres definition. 10 km og halvmaraton placeres ikke. Et testløb tager kvalitetspassets plads, og dagen før er kun roligt løb eller morgenløb. | Regel, løses af punkt 2 |
| P8 | Restitution efter testløb: et kvalitetspas før første tilladte dag bliver til ugens første rolige løb. | Regel |
| P9 | Kun 5k-2026's eget løb kan reelt være det primære mål. | Midlertidig |
| P10 | Blokke, deload og race-uge er den importerede plans. Label følger testløbet. | Midlertidig |
| P11 | Pas, som motoren placerer, får et fast ID ud fra plan, dag, type og titel. | Teknisk |
| P12 | Appen viser den plan, der senest blev opdateret (én atlet). | Teknisk |

### Feature-006 (mål)

| # | Valg | Gruppe |
|---|---|---|
| M1 | Plan start sættes af det første mål: mandagen efter dagens dato. Den bevares, når målet skiftes eller fjernes. | Regel |
| M2 | Planens længde er uger fra Plan start til og med målugen. "Mindst 4 uger" regnes som mindst 28 dage. | Regel |
| M3 | "Run longer" har ingen distance, ingen forudsagt tid og kan ikke vælges direkte. Et nyt mål erstatter den. | Regel |
| M4 | CMD-01 afviser ikke et nyt mål, der flytter et længere testløb ind i de sidste 8 uger. Goals viser det kun med en begrundelse. | Beslut: afvis eller advar? |
| M5 | Der er ingen regel om, at mål og testløb skal ligge efter i dag. | Beslut |
| M6 | Den forudsagte tid bruger LT-pacen fra de seneste zoner. | Regel |
| M7 | Rækkefølgen af kommandoer, når Goals gemmes. | Teknisk |

### Feature-007 (LT efter løb)

| # | Valg | Gruppe |
|---|---|---|
| L1 | Et løb er et testløb eller det primære mål. "Run longer" er ikke et løb. Kun løb, der er løbet og ikke har et resultat, kan få et. Et resultat kan ikke rettes. | Regel |
| L2 | Race result ligger under Goals. Today viser en påmindelse fra dagen efter løbet. | Regel |
| L3 | LT-puls foreslås kun fra 10 km og halvmaraton. Uden ny puls bevares den nuværende. | Regel. Ændres af punkt 3: kræver Garmin |
| L4 | Et nyt forslag erstatter et forslag, der venter. | Regel |
| L5 | Godkendelse afvises, hvis zonerne ikke kan beregnes ud fra den nye LT. | Regel |
| L6 | "Threshold-aktiviteterne fra de seneste uger" er de seneste 4 uger. | Regel |
| L7 | Finishing time og gennemsnitspuls skal være hele tal over 0. | Regel |
| L8 | Planen genberegnes fra næste mandag efter en godkendt LT. | Regel (står delvist i modellen via stimuli) |

**Samlet:**
- 26 regler skal ind i modellen.
- 5 er midlertidige og forsvinder med plan-motoren.
- 4 er tekniske og bliver i README'en.
- 2 kræver en beslutning (M4 og M5).
- G9 løses af punkt 3, og P7 og L3 ændres af punkt 2 og 3.
