# Race – definition

**Denne fil er den gældende definition af løb over en valgt distance i alle programmer: testløb og målløb på 5 km, 10 km, halvmaraton og manuel distance.** *Udkast 2026-11-08, ikke godkendt.*

**Type:** Race

## Formål
- Løbe så hurtigt som muligt over den valgte distance
- Måle aktuel form og give grundlag for et LT-forslag (Feature-007), så paces følger aktuel form og ikke målform (se Training-paradigme.md, kerneprincip 3)
- Som testløb: fungere som racespecifik træning undervejs i planen (se Training-paradigme.md, Skarpning og taper)

## Anvendelse
- Bruges til **testløb og målløb**, som atleten har planlagt i sine mål (Feature-006)
- Et løb tager pladsen for ugens kvalitetspas. Dagen før er rolig eller hvile, og dagen efter følger Training-Recovery.md (Dosering)
- Målløbet ligger i race-ugen og er planens sidste pas
- Et testløb, der er længere end målløbet, placeres kun mere end 8 uger før målløbet (Feature-006)
- Løbes som officielt løb, parkrun eller på flad, afmålt rute
- 5 km har også sin egen definition (Training-5KTest.md), som gælder for 5 km-testen i race-ugen. Mile-testen er type Speed (test) og ligger på speed-dagen (Training-MileTest.md)

## Intensitetsniveauer
| Del | Pace | Puls | Bruges |
|---|---|---|---|
| Opvarmning | Easy/long-zonen | Easy/long-zonen | Rolig start |
| Strides | Hurtigt og afslappet, op mod racepace | Styres ikke | Klargøring af benene |
| Løbet | Forventet racepace, jævnt fordelt | Se Styring | Hele distancen |
| Nedløb | Restitutionszonen | Restitutionszonen | Rolig |

Forventet racepace er den forudsagte tid for distancen ud fra aktuel LT-pace (VDOT, Feature-006). Konkrete værdier står i programmet og i Athlete-zones.md.

## Standardformat
- **Opvarmning + 4 × 20″ strides + løbet + nedløb**
- Første km må ikke løbes hurtigere end forventet racepace

## Varianter
| Variant | Indhold | Bruges |
|---|---|---|
| 5 km | Opvarmning + 4 × 20″ strides + 5 km + nedløb | Testløb (se også Training-5KTest.md) |
| 10 km | Opvarmning + 4 × 20″ strides + 10 km + nedløb | Testløb eller målløb |
| Halvmaraton | Kort opvarmning + 2 × 20″ strides + 21,1 km + nedløb | Testløb mere end 8 uger før et kortere målløb, eller målløb |
| Manuel distance | Som nærmeste distance ovenfor, rundet op | Når atleten har angivet en anden distance |

## Dosering
- Løbet tæller med i ugens volumen (se Plan-regler.md)
- Restitutionen efter løbet afhænger af distancen og står i Training-Recovery.md (Dosering)
- Højst ét løb pr. uge, og aldrig i en deload-uge

## Styring
- **5 km:** Pace styrer de første 3 km, derefter følelse. Pulsen bruges ikke til styring
- **10 km:** Pace styrer første halvdel, derefter følelse. Pulsen ligger normalt omkring LT-puls og bruges kun som kontrol
- **Halvmaraton:** Pace styrer, puls kontrollerer. Pulsen ligger normalt lidt under LT-puls; når den LT-puls før de sidste 5 km, sættes tempoet ned
- Varme, stærk vind eller kuperet rute: justér forventet tid i stedet for at presse pacen
- Afbryd ved smerte i sener eller led – et løb er ikke værd at blive skadet for

## Vurdering af data
- Notér tid og km-splits. Gennemsnitspuls og maxpuls, når løbet er registreret med en Garmin-aktivitet
- **Ny LT-pace** beregnes med VDOT ud fra tiden og foreslås atleten (Feature-007)
- **Ny LT-puls** foreslås kun ud fra 10 km og halvmaraton, og kun når gennemsnitspulsen er kendt fra Garmin. Et resultat, der er tastet manuelt (distance og tid), giver kun en ny LT-pace
- Athlete-zones.md opdateres først, når atleten har godkendt forslaget
- Jævne eller negative splits = god pacing og fartudholdenhed. Falder tempoet markant i sidste del, var forventet racepace for høj, eller formen er ikke til distancen endnu
