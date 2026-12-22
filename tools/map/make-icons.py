#!/usr/bin/env python3
"""Writes MapIcons.kt from the Material icons package (Apache 2.0, npm @material-design-icons/svg).
Usage: make-icons.py <package/filled folder> > MapIcons.kt"""
import re, sys, pathlib
KINDS = dict(HOSPITAL='local_hospital', CLINIC='medical_services', PHARMACY='medication', DENTIST='medical_services', VET='pets', POLICE='local_police',
    FIRE_STATION='fire_truck', ASSEMBLY='groups', FUEL='local_gas_station', CHARGING='ev_station', PARKING='local_parking', CAR_REPAIR='build', CAR_WASH='local_car_wash',
    CAR_RENTAL='car_rental', ATM='payments', BANK='account_balance', EXCHANGE='currency_exchange', POST='local_post_office', SUPERMARKET='shopping_cart', BAKERY='bakery_dining',
    MALL='local_mall', MARKET='storefront', SHOP='storefront', HAIRDRESSER='content_cut', RESTAURANT='restaurant', CAFE='local_cafe', FAST_FOOD='lunch_dining', BAR='local_bar',
    HOTEL='hotel', CAMP='cabin', MOSQUE='mosque', CHURCH='church', SYNAGOGUE='synagogue', WORSHIP='mosque', SCHOOL='school', KINDERGARTEN='child_care', UNIVERSITY='school',
    COURSE='school', LIBRARY='local_library', MUSEUM='museum', HISTORIC='fort', ATTRACTION='photo_camera', VIEWPOINT='visibility', CINEMA='movie', THEATRE='theater_comedy',
    CULTURE='theater_comedy', PARK='park', PLAYGROUND='toys', BEACH='beach_access', PICNIC='deck', PEAK='landscape', SPRING='water_drop', CAVE='landscape', SPORT='fitness_center',
    STADIUM='stadium', TOWN_HALL='account_balance', GOVERNMENT='account_balance', COURT='gavel', EMBASSY='flag', OFFICE='business', INDUSTRY='factory', AIRPORT='flight',
    BUS_TERMINAL='directions_bus', TRAIN='train', METRO='directions_subway', TRAM='tram', BUS_STOP='directions_bus', FERRY='directions_boat', TAXI='local_taxi', CABLE_CAR='tram',
    HARBOUR='anchor', REST_AREA='local_cafe', TOILETS='wc', CEMETERY='place', TOWER='flag', RECYCLING='recycling')
TURNS = dict(START='straight', STRAIGHT='straight', KEEP_RIGHT='fork_right', KEEP_LEFT='fork_left', SLIGHT_RIGHT='turn_slight_right', SLIGHT_LEFT='turn_slight_left', RIGHT='turn_right',
    LEFT='turn_left', SHARP_RIGHT='turn_sharp_right', SHARP_LEFT='turn_sharp_left', U_TURN='u_turn_left', ROUNDABOUT='roundabout_right', EXIT='ramp_right', MERGE='merge',
    FERRY='directions_boat', STEPS='stairs', ARRIVE='sports_score')
UI = 'search close layers my_location navigation volume_up volume_off swap_vert add remove home work star place directions directions_car directions_walk directions_bike explore more_vert arrow_back share light_mode dark_mode phone schedule history delete route'.split()
src = pathlib.Path(sys.argv[1])
def shape(n):
    s = (src / f'{n}.svg').read_text()
    out = re.findall(r'<path [^>]*?\bd="([^"]+)"', re.sub(r'<path [^>]*fill="none"[^>]*>', '', s))
    out += [f'M{p.split()[0].replace(",", " ")}' + ''.join(f'L{q.replace(",", " ")}' for q in p.split()[1:]) + 'z' for p in re.findall(r'<polygon [^>]*?points="([^"]+)"', s) if ',' in p]
    for x, y, w, h in re.findall(r'<rect x="([\d.]+)" y="([\d.]+)" width="([\d.]+)" height="([\d.]+)"', s): out.append(f'M{x} {y}h{w}v{h}H{x}z')
    for m in re.finditer(r'<circle cx="([\d.]+)" cy="([\d.]+)" r="([\d.]+)"', s):
        cx, cy, r = map(float, m.groups()); out.append(f'M{cx-r} {cy}a{r} {r} 0 1 0 {2*r} 0a{r} {r} 0 1 0 {-2*r} 0z')
    assert out, n
    return ''.join('M0 0' + p if p[0] == 'm' else p for p in out)
names = sorted(set(KINDS.values()) | set(TURNS.values()) | set(UI))
k = ['package io.github.ahmetdurmus1218.jarvis.core.map', '',
     '/** Signs of the map: Material icons (Google, Apache License 2.0) as 24 × 24 outlines. Written by tools/map/make-icons.py. */',
     'object MapIcons {', '    private val SHAPES = mapOf(']
k += [f'        "{n}" to "{shape(n)}",' for n in names]
k += ['    )', '    private val KINDS = mapOf(' + ', '.join(f'PlaceKind.{a} to "{b}"' for a, b in KINDS.items()) + ')',
      '    private val TURNS = mapOf(' + ', '.join(f'Maneuver.{a} to "{b}"' for a, b in TURNS.items()) + ')', '',
      '    /** The outline of [name] as closed rings of x, y in 0..24; filled even–odd. */',
      '    fun rings(name: String): List<FloatArray> = SHAPES[name]?.let(SvgPath::rings).orEmpty()',
      '    fun path(name: String): String = SHAPES.getValue(name)',
      '    fun of(kind: PlaceKind): String? = KINDS[kind]',
      '    fun of(turn: Maneuver): String = TURNS.getValue(turn)', '}', '']
sys.stdout.write('\n'.join(k))
