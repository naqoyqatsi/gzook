package store

import "context"

// Export is all data a family has on the server, apart from keys and codes.
type Export struct {
	ExportedAt    int64          `json:"exported_at"`
	Family        Family         `json:"family"`
	ChildDevices  []ChildExport  `json:"child_devices"`
	Notifications []Notification `json:"notifications"`
	Requests      []Request      `json:"requests"`
	Tasks         []Task         `json:"tasks"`
	TaskDays      []TaskDay      `json:"task_days"`
}

type ChildExport struct {
	Rules    Rules      `json:"rules"`
	Apps     AppList    `json:"installed_apps"`
	Usage    []UsageDay `json:"usage"`
	Commands []Command  `json:"commands"`
}

func (s *Store) Export(ctx context.Context, family string) (Export, error) {
	e := Export{ExportedAt: s.now(), ChildDevices: []ChildExport{}}
	var err error
	if e.Family, err = s.Family(ctx, family); err != nil {
		return e, err
	}
	child := map[string]bool{}
	for _, m := range e.Family.Members {
		child[m.ID] = m.Role == RoleChild
	}
	for _, d := range e.Family.Devices {
		if !child[d.MemberID] {
			continue
		}
		var c ChildExport
		if c.Rules, err = s.Rules(ctx, family, d.ID); err != nil {
			return e, err
		}
		if c.Apps, err = s.Apps(ctx, family, d.ID); err != nil {
			return e, err
		}
		if c.Usage, err = s.Usage(ctx, family, d.ID, "0000-00-00", "9999-99-99"); err != nil {
			return e, err
		}
		if c.Commands, err = s.Commands(ctx, family, d.ID, false); err != nil {
			return e, err
		}
		e.ChildDevices = append(e.ChildDevices, c)
	}
	if e.Notifications, err = s.Notifications(ctx, family, 0, -1); err != nil {
		return e, err
	}
	if e.Requests, err = s.Requests(ctx, family, ""); err != nil {
		return e, err
	}
	e.Tasks, e.TaskDays, err = s.AllTasks(ctx, family)
	return e, err
}
