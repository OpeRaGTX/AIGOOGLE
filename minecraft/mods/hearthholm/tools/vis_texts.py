"""VIS texts (Claude): the visual waves (VIS3 maps: compass, scale bar, hover info, marker names).
Imported by gen_lang.py last (T.update(vis_texts.TEXTS)). Present tense only, no gendered past-tense verbs."""

TEXTS = {
    "gui.hearthholm.map.north": ("N", "С"),
    "gui.hearthholm.map.scale": ("%s blocks", "%s бл."),
    "gui.hearthholm.map.coords": ("X %s · Z %s", "X %s · Z %s"),
    "gui.hearthholm.map.you": ("You are here", "Вы здесь"),
    "gui.hearthholm.map.marker.site": ("Work site", "Рабочее место"),
    "gui.hearthholm.map.marker.chest": ("Chest", "Сундук"),
    "gui.hearthholm.map.marker.warehouse": ("Warehouse", "Склад"),
    "gui.hearthholm.map.marker.hall": ("Town hall", "Ратуша"),
    "gui.hearthholm.map.marker.bed_open": ("Bed", "Кровать"),
    "gui.hearthholm.map.marker.bed_closed": ("Bed in a closed place", "Кровать в закрытом месте"),
    "gui.hearthholm.map.land.own": ("Town land", "Земля города"),
    "gui.hearthholm.map.land.quarter": ("Quarter", "Квартал"),
    "gui.hearthholm.map.land.foreign": ("A neighbour's land", "Земля соседа"),
    "gui.hearthholm.map.land.zone": ("In the zone", "В зоне"),
}
