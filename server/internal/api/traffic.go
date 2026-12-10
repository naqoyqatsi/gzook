package api

import (
	"context"
	"sync"

	"gzook/server/internal/store"
)

// meter collects data volumes in memory until they are saved.
type meter struct {
	mu      sync.Mutex
	volumes map[string]store.Traffic
}

func newMeter() *meter { return &meter{volumes: map[string]store.Traffic{}} }

func (m *meter) add(family string, t store.Traffic) {
	m.mu.Lock()
	defer m.mu.Unlock()
	sum := m.volumes[family]
	sum.In += t.In
	sum.Out += t.Out
	sum.Relay += t.Relay
	m.volumes[family] = sum
}

func (m *meter) take() map[string]store.Traffic {
	m.mu.Lock()
	defer m.mu.Unlock()
	volumes := m.volumes
	m.volumes = map[string]store.Traffic{}
	return volumes
}

// SaveTraffic writes the collected volumes to the database. If that fails they
// are kept for the next time.
func (s *Server) SaveTraffic(ctx context.Context) error {
	volumes := s.meter.take()
	if len(volumes) == 0 {
		return nil
	}
	err := s.store.AddTraffic(ctx, volumes)
	if err != nil {
		for family, t := range volumes {
			s.meter.add(family, t)
		}
	}
	return err
}
