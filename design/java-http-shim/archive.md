## JP-D20

- **JP-D20** *(superseded; by EO-D52)* **Two files with one id and one contract id make that ref a failing candidate.**
  `EO-D50` point 1 keeps the second file listed as a failing candidate, but a `ComponentRef` is only the component id
  and the contract id, so the winner and the loser have the same ref and `describe` and `start` of the ref cannot
  address the loser alone. Proposed for the HTTP shim:
  1. The ref is listed once, and `describe` and `start` of it raise `ComponentFailed`, whose reason names every file
     that defines it (the first and each later one). No file wins, because the ref cannot be told apart.
  2. A third file with the same ref is named in the same reason.
  3. The same holds for a duplicate whose first file is itself a failing candidate.
