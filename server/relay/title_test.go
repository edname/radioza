package relay

import "testing"

// Pavyzdžiai – tikri pavadinimai iš serverio žurnalo (2026-12-05–06).
func TestCleanTitle(t *testing.T) {
	xml := `<?xml version="1.0" encoding="utf-8"?><RadioInfo><Table><DB_ALBUM_NAME>Vários: Aladdin</DB_ALBUM_NAME>` +
		`<DB_DALET_ARTIST_NAME>Ricardo Monteiro</DB_DALET_ARTIST_NAME><DB_DALET_TITLE_NAME>Príncipe Ali [Aladdin]</DB_DALET_TITLE_NAME>` +
		`<DB_RADIO_NAME>RC Kids</DB_RADIO_NAME><DB_SONG_NAME>Príncipe Ali</DB_SONG_NAME></Table></RadioInfo>`
	for _, c := range []struct{ raw, station, want string }{
		// tikros dainos – nekeičiamos
		{"ROBBIE WILLIAMS - The Road To Mandalay", "RELAX FM Lietuva", "ROBBIE WILLIAMS - The Road To Mandalay"},
		{"U2 - SILENCIO", "Radio X", "U2 - SILENCIO"},
		{"Хлеб - БЫВШИЙ", "Радио", "Хлеб - БЫВШИЙ"},
		{"Make Some Noise Kids - Sinterklaas", "Make Some Noise Kids", "Make Some Noise Kids - Sinterklaas"},
		{"Liquid Drum and Bass Mix 117", "Liquid DnB Station", "Liquid Drum and Bass Mix 117"},
		{"LIETUS - VISOS LIETUVOS MUZIKA", "Radio Lietus", "LIETUS - VISOS LIETUVOS MUZIKA"}, // šūkis – paliekama
		{"  KATY PERRY,   SKIP MARLEY - Chained\tTo The Rhythm ", "x", "KATY PERRY, SKIP MARLEY - Chained To The Rhythm"},
		// XML – ištraukiama daina
		{xml, "Rádio Comercial Kids", "Ricardo Monteiro - Príncipe Ali [Aladdin]"},
		{`<?xml version="1.0"?><RadioInfo><Table><DB_DALET_TITLE_NAME>O descanso &amp; paz</DB_DALET_TITLE_NAME></Table></RadioInfo>`, "RC", "O descanso & paz"},
		{`<?xml version="1.0"?><RadioInfo><Table><DB_RADIO_NAME>RC Kids</DB_RADIO_NAME></Table></RadioInfo>`, "RC", ""},
		// šiukšlės
		{"", "x", ""}, {"-", "x", ""}, {"(n", "x", ""}, {"Unknown", "FUN KIDS RADIO", ""},
		{"Radio Art - Upgrade to Premium", "Radio Art - Morning Wake Up", ""},
		{"Download our free - mobile application", "Radio Art - Morning Wake Up", ""},
		{"REKLAMA", "Radio Lietus", ""},
		{"M1", "Radijo stotis M-1", ""}, {"M1PLIUS", "M-1 Plius", ""}, {"LIETUS", "Radio Lietus", ""},
		{"Kiss Türk", "Kiss Türk", ""}, {"radio SAW Hits für Kids", "radio SAW-Hits für Kids", ""},
		{"nrjaudio_314015 - nrjaudio_314015", "NRJ", ""}, {"Listen.FM - Listen.FM", "Listen FM", ""},
		{"Radio Swiss Jazz - www.radioswissjazz.ch", "Radio Swiss Jazz", ""},
		{"RADIO TRANSDUTOR - TRANSDUTOR.COM", "Radio Transdutor - Underground Electronic Music", ""},
		{"Make Some Noise Kids - Make Some Noise Kidsradio", "Make Some Noise Kids", ""},
		// iHeart, Hotmix, skyrikliai
		{`Blink 182 - text="I Miss You" song_spot="M" spotInstanceId="-1" length="00:03:46"`, "100.3 The Edge (KDJE)", "Blink 182 - I Miss You"},
		{`- text="IHC-CLR9/ROCK-REJOINS" song_spot="T" spotInstanceId="-1"`, "100.3 The Edge (KDJE)", ""},
		{`title="Misery Business",artist="PARAMORE",url="song_spot="F" MediaBaseId="0"`, "100.3 The Edge (KDJE)", "PARAMORE - Misery Business"},
		{`title="KDJE-FM-LINER G-1",artist="",url="song_spot="F"`, "100.3 The Edge (KDJE)", ""},
		{"BOOBA - Mon Son ||  || S || fe513f8e-ac12-4407-8618-530001f38e24", "Hotmix HipHop", "BOOBA - Mon Son"},
		{"Bruno Mars; ;  - 24K Magic", "Positively Good Morning", "Bruno Mars - 24K Magic"},
		{"Advert: - Live365 - Advertisement", "101 SMOOTH JAZZ", ""},
		{"Advert: - Advert:", "100% ACID JAZZ", ""},
		{"181.fm - 181.FM - THIS STATION WILL CONTINUE AFTER THIS BREAK", "181.FM - Christmas Kids", ""},
		{"Alessi Rose - Fun /2026.10/", "European Hit Radio", "Alessi Rose - Fun /2026.10/"},
		{"10057 - 10057", "Nostalgie HQ", ""}, {"10:49", "La Mejor", ""},
		// „Unknown“ viena pusė – lieka kita
		{"Unknown - Polis Kids V [1Nt1]", "Polis 91.1 HeyKids", "Polis Kids V [1Nt1]"},
		{"Queen - Unknown", "Classic Rock", "Queen"},
	} {
		if got := CleanTitle(c.raw, c.station); got != c.want {
			t.Errorf("CleanTitle(%q, %q) = %q, laukta %q", c.raw, c.station, got, c.want)
		}
	}
}
