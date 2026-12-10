package api

import (
	"encoding/base64"
	"encoding/json"
	"os"
	"sync"
	"testing"

	"github.com/santhosh-tekuri/jsonschema/v6"
)

const contractPath = "../../../contract/api.json"

// contract checks messages against contract/api.json.
type contract struct {
	mu       sync.Mutex
	compiler *jsonschema.Compiler
	doc      struct {
		Methods map[string]struct {
			Who     string
			Example struct{ Params, Result any }
		}
		Events       map[string]struct{ Example any }
		Pushes       map[string]struct{ Example any }
		ErrorExample any `json:"error_example"`
		LoginExample struct {
			ServerURL  string `json:"server_url"`
			DeviceID   string `json:"device_id"`
			Challenge  string
			SignedText string `json:"signed_text"`
			PublicKey  string `json:"public_key"`
			Signature  string
		} `json:"login_example"`
	}
}

var loadContract = sync.OnceValue(func() *contract {
	file, err := os.ReadFile(contractPath)
	if err != nil {
		panic(err)
	}
	c := &contract{compiler: jsonschema.NewCompiler()}
	if err := json.Unmarshal(file, &c.doc); err != nil {
		panic(err)
	}
	var raw any
	if err := json.Unmarshal(file, &raw); err != nil {
		panic(err)
	}
	if err := c.compiler.AddResource("contract.json", raw); err != nil {
		panic(err)
	}
	return c
})

// check validates v against the schema at a JSON pointer such as
// "/methods/rules.get/result".
func (c *contract) check(t *testing.T, pointer string, v any) {
	t.Helper()
	c.mu.Lock()
	schema, err := c.compiler.Compile("contract.json#" + pointer)
	c.mu.Unlock()
	if err != nil {
		t.Errorf("%s: %v", pointer, err)
		return
	}
	// A round trip gives v the types that the validator expects.
	text, _ := json.Marshal(v)
	var plain any
	json.Unmarshal(text, &plain)
	if err := schema.Validate(plain); err != nil {
		t.Errorf("%s doesn't match the contract: %v\n%s", pointer, err, text)
	}
}

func TestContract(t *testing.T) {
	f := newFixture(t)
	c := loadContract()
	who := map[access]string{public: "public", anyDevice: "any", child: "child", parent: "parent", admin: "admin"}
	for name, m := range f.server.methods {
		if got := c.doc.Methods[name].Who; got != who[m.access] {
			t.Errorf("%s: the contract says %q, the server %q", name, got, who[m.access])
		}
	}
	for name, m := range c.doc.Methods {
		if _, ok := f.server.methods[name]; !ok {
			t.Errorf("%s is missing in the server", name)
		}
		c.check(t, "/methods/"+name+"/params", m.Example.Params)
		c.check(t, "/methods/"+name+"/result", m.Example.Result)
	}
	for name, e := range c.doc.Events {
		c.check(t, "/events/"+name+"/schema", e.Example)
	}
	for name, p := range c.doc.Pushes {
		c.check(t, "/pushes/"+name+"/schema", p.Example)
	}
	c.check(t, "/$defs/error", c.doc.ErrorExample)

	l := c.doc.LoginExample
	if got := string(loginText(l.ServerURL, l.DeviceID, l.Challenge)); got != l.SignedText {
		t.Errorf("signed text: got %q, want %q", got, l.SignedText)
	}
	key, err := parseKey(l.PublicKey)
	if err != nil {
		t.Fatal(err)
	}
	signature, _ := base64.StdEncoding.DecodeString(l.Signature)
	if !validSignature(key, []byte(l.SignedText), signature) {
		t.Error("the example signature is rejected")
	}
}
