package relay

import (
	"time"

	"radioza/server/stations"
)

// Observer – stoties darbo įvykiai kokybės suvestinei (quality paketas, main.go). Kviečiama ne po užraktu;
// turi būti greita. nil Config.Observer – nerenkama.
type Observer interface {
	// Conn – baigta jungtis prie stoties arba šokinėjimo gabalas (Event.Kind: end, freeze, grab, fail).
	Conn(st stations.Station, e Event)
	// Hop – šokinėjimo režimas baigėsi po d (rado neužšąlančią jungtį, pasidavė arba hub'as sustabdytas).
	Hop(st stations.Station, d time.Duration)
	// Dead – serveris pasidavė: stotis neveikia.
	Dead(st stations.Station, err error)
	// Listened – klausytojas atsijungė nuo srauto.
	Listened(st stations.Station, l Listened)
	// Warmed – šildymui sukurtas hub'as baigėsi; used – ar kas nors juo klausė.
	Warmed(st stations.Station, used bool)
}

// Listened – vieno klausytojo prisijungimo suvestinė.
type Listened struct {
	Dur       time.Duration
	Starved   int   // kartai, kai ≥ StarveMin nebuvo ką siųsti (stotis vėlavo)
	StarvedMs int64 // jų bendra trukmė
	Overruns  int   // klausytojas per lėtas – peršokta į priekį
	Cold      bool  // atėjus stoties duomenų dar nebuvo (ne šilta stotis)
	ReadyMs   int64 // kiek laukta stoties duomenų (šiltai – ~0)
}

// StarveMin – nuo kiek laikoma, kad klausytojui „nebuvo ką siųsti“ (įprastai duomenys ateina kas < 1 s).
const StarveMin = 3 * time.Second

func (h *Hub) observe(f func(o Observer)) {
	if h.cfg.Observer != nil {
		f(h.cfg.Observer)
	}
}
