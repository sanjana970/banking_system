import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Online Banking System (Mini Project) - Single-file console app
 * Features:
 *  - User signup/login (passwords hashed with SHA-256)
 *  - View balance
 *  - Deposit / Withdraw
 *  - Transfer to another account
 *  - Transaction history (debit/credit with timestamps)
 *
 * Compile: javac BankingApp.java
 * Run:     java BankingApp
 */
public class BankingApp {

    // ====== MODELS ======
    static class User {
        final String userId;
        final String name;
        final String email; // unique
        final String passwordHash;
        final String accountNumber; // 12-digit

        User(String userId, String name, String email, String passwordHash, String accountNumber) {
            this.userId = userId;
            this.name = name;
            this.email = email;
            this.passwordHash = passwordHash;
            this.accountNumber = accountNumber;
        }
    }

    enum TxType { DEPOSIT, WITHDRAW, TRANSFER_IN, TRANSFER_OUT }

    static class Transaction {
        final String txId;
        final String accountNumber;
        final TxType type;
        final double amount;
        final String note;
        final LocalDateTime createdAt;
        final double postBalance; // balance after this tx

        Transaction(String txId, String accountNumber, TxType type, double amount, String note, double postBalance) {
            this.txId = txId;
            this.accountNumber = accountNumber;
            this.type = type;
            this.amount = amount;
            this.note = note;
            this.postBalance = postBalance;
            this.createdAt = LocalDateTime.now();
        }
    }

    static class Account {
        final String accountNumber;
        final String userId;
        double balance;

        Account(String accountNumber, String userId) {
            this.accountNumber = accountNumber;
            this.userId = userId;
            this.balance = 0.0;
        }
    }

    // ====== SIMPLE IN-MEMORY "DB" ======
    static class InMemoryDB {
        final Map<String, User> usersByEmail = new HashMap<>();
        final Map<String, User> usersByAccount = new HashMap<>();
        final Map<String, Account> accounts = new HashMap<>();
        final Map<String, List<Transaction>> txByAccount = new HashMap<>();
    }

    // ====== UTIL ======
    static class SecurityUtils {
        static String sha256(String input) {
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                for (byte b : hash) sb.append(String.format("%02x", b));
                return sb.toString();
            } catch (Exception e) {
                throw new RuntimeException("Hashing failed: " + e.getMessage());
            }
        }

        static String generateAccountNumber(Random r) {
            // 12-digit number not starting with 0
            StringBuilder sb = new StringBuilder();
            sb.append(1 + r.nextInt(9));
            for (int i = 0; i < 11; i++) sb.append(r.nextInt(10));
            return sb.toString();
        }
    }

    // ====== SERVICES ======
    static class AuthService {
        private final InMemoryDB db;

        AuthService(InMemoryDB db) { this.db = db; }

        User signup(String name, String email, String password) {
            if (db.usersByEmail.containsKey(email.toLowerCase())) {
                throw new IllegalArgumentException("Email already registered.");
            }
            String userId = UUID.randomUUID().toString();
            String accountNumber;
            Random r = new Random();
            do { accountNumber = SecurityUtils.generateAccountNumber(r); }
            while (db.usersByAccount.containsKey(accountNumber));

            String hash = SecurityUtils.sha256(password);
            User user = new User(userId, name, email.toLowerCase(), hash, accountNumber);
            Account acc = new Account(accountNumber, userId);

            db.usersByEmail.put(user.email, user);
            db.usersByAccount.put(accountNumber, user);
            db.accounts.put(accountNumber, acc);
            db.txByAccount.put(accountNumber, new ArrayList<>());
            return user;
        }

        User login(String email, String password) {
            User u = db.usersByEmail.get(email.toLowerCase());
            if (u == null) throw new IllegalArgumentException("No user with that email.");
            if (!u.passwordHash.equals(SecurityUtils.sha256(password))) {
                throw new IllegalArgumentException("Invalid credentials.");
            }
            return u;
        }
    }

    static class BankingService {
        private final InMemoryDB db;

        BankingService(InMemoryDB db) { this.db = db; }

        double getBalance(String accountNumber) {
            Account a = mustGetAccount(accountNumber);
            return a.balance;
        }

        void deposit(String accountNumber, double amt, String note) {
            if (amt <= 0) throw new IllegalArgumentException("Amount must be positive.");
            Account a = mustGetAccount(accountNumber);
            a.balance += amt;
            record(accountNumber, TxType.DEPOSIT, amt, note, a.balance);
        }

        void withdraw(String accountNumber, double amt, String note) {
            if (amt <= 0) throw new IllegalArgumentException("Amount must be positive.");
            Account a = mustGetAccount(accountNumber);
            if (a.balance < amt) throw new IllegalArgumentException("Insufficient balance.");
            a.balance -= amt;
            record(accountNumber, TxType.WITHDRAW, amt, note, a.balance);
        }

        void transfer(String fromAccount, String toAccount, double amt, String note) {
            if (fromAccount.equals(toAccount)) throw new IllegalArgumentException("Cannot transfer to same account.");
            if (amt <= 0) throw new IllegalArgumentException("Amount must be positive.");

            Account src = mustGetAccount(fromAccount);
            Account dst = mustGetAccount(toAccount);

            if (src.balance < amt) throw new IllegalArgumentException("Insufficient balance.");

            // debit
            src.balance -= amt;
            record(fromAccount, TxType.TRANSFER_OUT, amt, "To " + toAccount + " | " + note, src.balance);

            // credit
            dst.balance += amt;
            record(toAccount, TxType.TRANSFER_IN, amt, "From " + fromAccount + " | " + note, dst.balance);
        }

        List<Transaction> history(String accountNumber) {
            return new ArrayList<>(db.txByAccount.getOrDefault(accountNumber, List.of()));
        }

        private Account mustGetAccount(String accountNumber) {
            Account a = db.accounts.get(accountNumber);
            if (a == null) throw new IllegalArgumentException("Account not found: " + accountNumber);
            return a;
        }

        private void record(String accountNumber, TxType type, double amt, String note, double postBalance) {
            List<Transaction> list = db.txByAccount.get(accountNumber);
            Transaction t = new Transaction(UUID.randomUUID().toString(), accountNumber, type, amt, note, postBalance);
            list.add(t);
        }
    }

    // ====== CONSOLE UI ======
    public static void main(String[] args) {
        Scanner sc = new Scanner(System.in);
        InMemoryDB db = new InMemoryDB();
        AuthService auth = new AuthService(db);
        BankingService bank = new BankingService(db);

        User current = null;

        println("\n=== Online Banking System (Mini Project) ===");

        outer:
        while (true) {
            if (current == null) {
                println("\n1) Sign up");
                println("2) Log in");
                println("0) Exit");
                print("Choose: ");
                String choice = sc.nextLine().trim();
                try {
                    switch (choice) {
                        case "1" -> {
                            print("Full name: ");
                            String name = sc.nextLine().trim();
                            print("Email: ");
                            String email = sc.nextLine().trim();
                            print("Password: ");
                            String pwd = sc.nextLine().trim();
                            current = auth.signup(name, email, pwd);
                            println("\n✅ Account created!");
                            println("Name: " + current.name);
                            println("Email: " + current.email);
                            println("Your Account No: " + current.accountNumber);
                        }
                        case "2" -> {
                            print("Email: ");
                            String email = sc.nextLine().trim();
                            print("Password: ");
                            String pwd = sc.nextLine().trim();
                            current = auth.login(email, pwd);
                            println("\n✅ Logged in as " + current.name + " | A/C: " + current.accountNumber);
                        }
                        case "0" -> { println("Goodbye!"); break outer; }
                        default -> println("Invalid option.");
                    }
                } catch (Exception e) {
                    println("❌ " + e.getMessage());
                }
            } else {
                println("\n--- Dashboard ---");
                println("1) View Balance");
                println("2) Deposit");
                println("3) Withdraw");
                println("4) Transfer");
                println("5) Transaction History");
                println("9) Logout");
                println("0) Exit");
                print("Choose: ");
                String choice = sc.nextLine().trim();
                try {
                    switch (choice) {
                        case "1" -> {
                            double bal = bank.getBalance(current.accountNumber);
                            println(String.format("Current balance: ₹%.2f", bal));
                        }
                        case "2" -> {
                            print("Amount to deposit: ");
                            double amt = Double.parseDouble(sc.nextLine().trim());
                            print("Note (optional): ");
                            String note = sc.nextLine().trim();
                            bank.deposit(current.accountNumber, amt, note);
                            println("✅ Deposited. New balance: ₹" +
                                    String.format("%.2f", bank.getBalance(current.accountNumber)));
                        }
                        case "3" -> {
                            print("Amount to withdraw: ");
                            double amt = Double.parseDouble(sc.nextLine().trim());
                            print("Note (optional): ");
                            String note = sc.nextLine().trim();
                            bank.withdraw(current.accountNumber, amt, note);
                            println("✅ Withdrawn. New balance: ₹" +
                                    String.format("%.2f", bank.getBalance(current.accountNumber)));
                        }
                        case "4" -> {
                            print("Recipient account number: ");
                            String to = sc.nextLine().trim();
                            print("Amount to transfer: ");
                            double amt = Double.parseDouble(sc.nextLine().trim());
                            print("Note (optional): ");
                            String note = sc.nextLine().trim();
                            bank.transfer(current.accountNumber, to, amt, note);
                            println("✅ Transferred. New balance: ₹" +
                                    String.format("%.2f", bank.getBalance(current.accountNumber)));
                        }
                        case "5" -> {
                            List<Transaction> txs = bank.history(current.accountNumber);
                            if (txs.isEmpty()) {
                                println("No transactions yet.");
                            } else {
                                println("\nTxID | Time | Type | Amount | Note | Balance");
                                DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
                                for (Transaction t : txs) {
                                    println(String.join(" | ",
                                            t.txId.substring(0, 8),
                                            t.createdAt.format(f),
                                            t.type.name(),
                                            String.format("₹%.2f", t.amount),
                                            (t.note == null || t.note.isBlank()) ? "-" : t.note,
                                            String.format("₹%.2f", t.postBalance)
                                    ));
                                }
                            }
                        }
                        case "9" -> {
                            println("Logged out.");
                            current = null;
                        }
                        case "0" -> { println("Goodbye!"); break outer; }
                        default -> println("Invalid option.");
                    }
                } catch (NumberFormatException nfe) {
                    println("❌ Please enter a valid number.");
                } catch (Exception e) {
                    println("❌ " + e.getMessage());
                }
            }
        }
        sc.close();
    }

    // tiny IO helpers
    static void println(String s) { System.out.println(s); }
    static void print(String s) { System.out.print(s); }
}
