package local.radar;

public final class RequestBudgetTest {
    private static void check(boolean result) {
        if (!result) throw new AssertionError();
    }

    public static void main(String[] args) {
        RequestBudget budget = new RequestBudget(3, 60000);
        check(budget.take(0) && budget.take(10) && budget.take(20));
        check(!budget.take(30) && !budget.take(59999));
        check(budget.take(60000) && !budget.take(60005) && budget.take(60010));
        budget.pauseUntil(200000);
        budget.pauseUntil(150000);
        check(!budget.take(199999) && budget.take(200000));
        check(RequestBudget.retryAfterMs(null) == 60000 && RequestBudget.retryAfterMs("5") == 60000);
        check(RequestBudget.retryAfterMs(" 120 ") == 120000 && RequestBudget.retryAfterMs("999999") == 3600000);
        check(RequestBudget.retryAfterMs("Fri, 01 Jan 2027 10:47:42 GMT") == 60000);
        System.out.println("Request budget tests passed");
    }
}
