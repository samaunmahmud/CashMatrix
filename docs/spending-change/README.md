# The spending-change worked example

`transactions.csv` is a month of fictional transactions on a fictional account, chosen so that every case the
breakdown has to handle appears once: a category where both causes pull the same way, one where they pull
against each other, one where only the average moved, one that is new, one that stopped, and one that did not
move at all. It also carries income rows, so the rule that money arriving is not spending gets checked, and the
same category in three different capitalisations.

`history.csv` is the monthly totals for the months before the two being compared. It is what the "usual swing"
is measured from, and it deliberately leaves some categories with too little history to judge.

`expected.properties` is what those transactions come to, worked out by `tools/spending_change_reference.py`.
Three implementations are held to it: the backend (`ChangeBreakdown.java`), the browser demo
(`spendingChange.js`) and the reference script itself, which CI reruns on every push.

Do not edit `expected.properties` by hand; see [docs/spending-change.md](../spending-change.md).
