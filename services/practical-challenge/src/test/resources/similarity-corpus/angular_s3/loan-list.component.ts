import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';

@Component({
  selector: 'app-Loan-list',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './Loan-list.component.html',
  styleUrl: './Loan-list.component.css'
})
export class LoanListComponent implements OnInit {
  constructor() { }

  ngOnInit(): void {
  }
}
