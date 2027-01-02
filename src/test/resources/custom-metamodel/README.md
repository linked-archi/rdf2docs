# Custom metamodel fixture

A metamodel that rdf2docs does not carry, and a model on it, for `CustomMetamodelTest`.

`cloudplatform/` is the folder the tests give to `generate` with `--metamodels`. It holds the metamodel's
documents and two of its icons. Beside them is the model, `payment-platform.ttl`, which the folder's reader
leaves out because it describes a model, not a metamodel.

The metamodel and the model are adapted from the Cloud Platform example of Linked.Archi Meta (its metamodel:
<https://meta.linked.archi/examples/cloudplatform/metamodel/>; its model:
<https://meta.linked.archi/examples/cloudplatform/model/>), by Kalin Maldzhanski, published by Linked.Archi under
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The changes:

- The metamodel's IRIs are under `https://example.org/cloudplatform/` and the model's under
  `https://example.org/payments/`, which nothing publishes, as for a metamodel that is not published.
- Four element types are kept, with their notation, the taxonomy, the two presentation contexts and the
  board's notation set. One viewpoint is kept as well: no page is made from its document, but the page of
  the view that conforms to it shows its IRI. The shapes, deliverable templates and reference data are left
  out, because no page reads them.
- The microservice's picture and the API gateway's glyph are drawn for the tests and kept in `icons/`. The
  managed database's picture is named but has no file, to show that such a picture is neither shown nor
  fetched.
- The taxonomy places the managed database with `skos:narrower`.
- The model is a short one with a view: a payment gateway serving two microservices, one of which accesses a
  database. The view conforms to the viewpoint. The model declares ArchiMate 4.0 as well as the extension, as a
  model on an extension should.
